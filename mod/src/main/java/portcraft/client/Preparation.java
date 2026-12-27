package portcraft.client;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import portcraft.Platform;
import portcraft.core.Invite;
import portcraft.mods.DownloadWatch;
import portcraft.mods.DownloadWatch.Arrival;
import portcraft.mods.Finding;
import portcraft.mods.Finding.Kind;
import portcraft.mods.ModChange;
import portcraft.mods.ModChange.Action;
import portcraft.mods.ModPlan;
import portcraft.mods.ModSheet;
import portcraft.mods.ModSources;
import portcraft.mods.ModSources.Source;
import portcraft.server.ModJar;
import portcraft.server.Progress;
import portcraft.server.ServerException;

/**
 * Ce qu'un ami accepte de changer dans ses mods pour rejoindre l'hôte : ses choix, les fichiers déjà reçus, et l'écran qui suit.
 * L'hôte n'y est plus pour rien. Tout se passe sur le fil principal du jeu, sauf mention contraire.
 */
final class Preparation {
	private final ModSheet host;
	private final List<Finding> findings;
	/** Pour revenir chez l'hôte une fois le jeu relancé, ou {@code null}. */
	private final Invite invite;
	/** Ce que le joueur veut changer, dans l'ordre de la liste. */
	private final Set<Finding> chosen = new HashSet<>();
	/** Remplis au fur et à mesure par le fil qui télécharge : après une panne, ce qui est reçu n'est pas repris. */
	private final Map<Finding, Source> sources = new ConcurrentHashMap<>();
	private final Map<Finding, Path> files = new ConcurrentHashMap<>();
	/** Le vrai nom de chaque mod reçu, d'après Modrinth ou le fichier lui-même : celui de la fiche vient de l'hôte, qui écrit ce qu'il veut. */
	private final Map<Finding, String> names = new ConcurrentHashMap<>();
	/** Les mods à prendre soi-même, dans le navigateur ou auprès de l'hôte. */
	private List<Finding> byHand = List.of();
	/** Ceux que le joueur a renoncé à chercher, jusqu'au prochain essai. */
	private final Set<Finding> skipped = new HashSet<>();
	/** D'où vient chaque fichier que le joueur a pris lui-même. */
	private final Map<Finding, Arrival> arrivals = new HashMap<>();
	/** Les pages déjà ouvertes : un fichier arrivé pendant que le joueur était revenu à la liste compte encore. */
	private final Map<Finding, DownloadWatch> watches = new HashMap<>();

	Preparation(ModSheet host, List<Finding> findings, Invite invite) {
		this.host = host;
		this.findings = List.copyOf(findings);
		this.invite = invite;
		for (Finding finding : findings) if (finding.blocking() && possible(finding) != null) chosen.add(finding);
	}

	ModSheet host() {
		return host;
	}

	Invite invite() {
		return invite;
	}

	/** Le nom de l'hôte, ou « ton ami ». */
	String friend() {
		return ModText.friend(host.host());
	}

	// ---- Les différences ----

	/** Ce qui compte pour entrer, puis le reste. Les mods conseillés n'en font pas partie. */
	List<Finding> needed() {
		List<Finding> needed = new ArrayList<>(findings.stream().filter(Finding::blocking).toList());
		findings.stream().filter(finding -> !finding.blocking() && finding.kind() != Kind.ADVISED).forEach(needed::add);
		return needed;
	}

	List<Finding> advised() {
		return findings.stream().filter(finding -> !finding.blocking() && finding.kind() == Kind.ADVISED).toList();
	}

	/** Ce que Portcraft peut faire contre cette différence, ou {@code null}. */
	static Action possible(Finding finding) {
		if (ModPlan.untouchable(finding.id())) return null;
		Path mine = finding.mine() == null ? null : finding.mine().file();
		return finding.onlyAsleep() && mine != null ? Action.ENABLE : switch (finding.kind()) {
			case MISSING -> Action.INSTALL;
			case OTHER_VERSION -> Action.REPLACE;
			case ADVISED -> mine == null ? Action.INSTALL : Action.REPLACE;
			case DISABLED -> mine == null ? null : Action.ENABLE;
			case EXTRA -> mine == null ? null : Action.DISABLE;
			case SETTINGS, BLOCK_STATES -> null;
		};
	}

	/**
	 * Vrai si le jeu a une chance de laisser entrer ce joueur tel quel. S'il manque un mod, ou s'il y en a un de trop, il refusera à
	 * coup sûr : le proposer ne ferait que perdre du temps.
	 */
	boolean canEnterAnyway() {
		return findings.stream().filter(Finding::blocking).map(Finding::kind)
				.allMatch(kind -> kind == Kind.OTHER_VERSION || kind == Kind.SETTINGS || kind == Kind.BLOCK_STATES);
	}

	boolean isChosen(Finding finding) {
		return chosen.contains(finding);
	}

	void toggle(Finding finding) {
		if (!chosen.remove(finding)) chosen.add(finding);
	}

	/** Combien de mods le joueur a choisi de changer. */
	int changing() {
		return chosen.size();
	}

	private boolean downloads(Finding finding) {
		return isChosen(finding) && (possible(finding) == Action.INSTALL || possible(finding) == Action.REPLACE);
	}

	/** Vrai si Modrinth devra être interrogé. */
	boolean asksModrinth() {
		return findings.stream().anyMatch(finding -> downloads(finding) && !files.containsKey(finding));
	}

	/** D'où vient ce mod, ou {@code null} tant que Portcraft ne l'a pas cherché. */
	Source source(Finding finding) {
		return sources.get(finding);
	}

	/** Le nom à montrer : le vrai dès qu'il est connu, sinon celui que donne l'hôte. */
	String name(Finding finding) {
		String real = AddonText.clean(names.getOrDefault(finding, ""), 60);
		return real.isEmpty() ? FriendModsScreen.nameOf(finding) : real;
	}

	/** Le nom donné par l'hôte s'il est trompeur, ou {@code null}. */
	String otherName(Finding finding) {
		if (finding.host() == null || !names.containsKey(finding)) return null;
		String theirs = AddonText.clean(finding.host().name(), 40);
		return plain(theirs).equals(plain(name(finding))) ? null : theirs;
	}

	private static String plain(String name) {
		return name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
	}

	/** La même chose en quelques mots, pour un fichier déjà reçu. */
	String origin(Finding finding) {
		Arrival arrival = arrivals.get(finding);
		if (arrival != null) {
			return switch (arrival.place()) {
				case CURSEFORGE -> "CurseForge";
				case MODRINTH -> "Modrinth";
				case OTHER -> AddonText.clean(arrival.site(), 40);
				case UNKNOWN -> ModText.FROM_FILE.get().getString();
			};
		}
		Source source = source(finding);
		String author = source == null || source.project() == null ? "" : AddonText.clean(source.project().author(), 24);
		return author.isEmpty() ? "Modrinth" : ModText.FROM_AUTHOR.get(author).getString();
	}

	/** La différence qui concerne ce mod, ou {@code null}. */
	Finding finding(String id) {
		return findings.stream().filter(finding -> finding.id().equals(id)).findFirst().orElse(null);
	}

	/** Les mods qui empêchent d'entrer, et que le joueur a laissés ou n'a pas trouvés. */
	List<Finding> leftBehind() {
		return findings.stream().filter(finding -> finding.blocking() && change(finding) == null).toList();
	}

	// ---- L'enchaînement ----

	/** Cherche et télécharge ce que le joueur a choisi, puis passe à la suite. {@code list} : où revenir en cas d'échec ou d'abandon. */
	void start(ColumnScreen list) {
		FriendMods.Status unfinished = FriendMods.unfinished();
		if (unfinished != null) {
			// Le nouveau changement serait refusé au dernier moment : mieux vaut le dire avant de télécharger.
			list.go(new ModResultScreen(list, unfinished));
			return;
		}
		skipped.clear();
		byHand = List.of();
		List<Finding> wanted = findings.stream().filter(finding -> downloads(finding) && !files.containsKey(finding)).toList();
		if (wanted.isEmpty()) {
			next(list);
			return;
		}
		list.go(new JobScreen<>(list, ModText.GETTING.get(), progress -> fetch(wanted, progress), done -> {
			byHand = wanted.stream().filter(finding -> sources.containsKey(finding) && !files.containsKey(finding)).toList();
			next(list);
		}));
	}

	/** Hors du fil du jeu. */
	private Void fetch(List<Finding> wanted, Progress progress) throws ServerException {
		sources.putAll(ModSources.find(wanted, Platform.loader(), Platform.gameVersion(), progress));
		Path waiting = ModPlan.waiting(FriendMods.folder());
		for (Finding finding : wanted) {
			Source source = sources.get(finding);
			if (source == null || !source.automatic()) continue;
			try {
				Path file = ModSources.download(source, waiting, progress);
				names.put(finding, source.project() != null ? source.project().title() : realName(file));
				files.put(finding, file);
			} catch (ServerException e) {
				// Un seul fichier inattendu ne doit pas arrêter les autres : le joueur pourra le choisir lui-même.
				if (e.reason() != ServerException.Reason.CHECKSUM_MISMATCH && e.reason() != ServerException.Reason.NOT_AVAILABLE) throw e;
				Sharing.LOGGER.warn("Mods : un fichier de Modrinth ne convient pas ({})", e.reason());
				// Le projet trouvé n'était pas le bon : ni son nom ni sa page ne doivent plus se montrer.
				sources.put(finding, ModSources.elsewhere(finding.host(), Platform.loader(), Platform.gameVersion()));
			}
		}
		return null;
	}

	/** Le nom écrit dans ce fichier, ou celui du fichier. Hors du fil du jeu. */
	static String realName(Path file) {
		String name = ModJar.read(file, Platform.loader()).name();
		return name.isBlank() ? file.getFileName().toString() : name;
	}

	/** Les mods que le joueur doit prendre lui-même, un par un, puis le récapitulatif. */
	private void next(ColumnScreen list) {
		for (Finding finding : byHand) {
			if (!isChosen(finding) || files.containsKey(finding) || skipped.contains(finding)) continue;
			list.go(new ModFileScreen(list, this, finding, byHand.indexOf(finding) + 1, byHand.size()));
			return;
		}
		List<ModChange> changes = findings.stream().map(this::change).filter(change -> change != null).toList();
		if (changes.isEmpty()) list.go(list);
		else list.go(new JobScreen<>(list, ModText.CHECKING.get(), progress -> ModSwapScreen.check(changes, host.host()), checked -> list.go(ModSwapScreen.of(list, checked, this))));
	}

	/**
	 * Le fichier est là, contrôlé et accepté par le joueur.
	 *
	 * @param name voir {@link #realName}
	 */
	void received(ColumnScreen list, Finding finding, Arrival arrival, Path file, String name) {
		arrivals.put(finding, arrival);
		names.put(finding, name);
		files.put(finding, file);
		next(list);
	}

	/** Ce que l'on attend depuis que la page de ce mod a été ouverte, ou {@code null}. */
	DownloadWatch watch(Finding finding) {
		DownloadWatch watch = watches.get(finding);
		return watch == null ? null : watch.again();
	}

	/** @param watch {@code null} si le dossier ne se lit plus */
	void watching(Finding finding, DownloadWatch watch) {
		if (watch == null) watches.remove(finding);
		else watches.put(finding, watch);
	}

	void skip(ColumnScreen list, Finding finding) {
		skipped.add(finding);
		next(list);
	}

	/** Le changement prévu pour ce mod, ou {@code null} s'il reste comme il est. */
	private ModChange change(Finding finding) {
		ModChange change = isChosen(finding) ? ModPlan.change(finding, files.get(finding)) : null;
		// Ce nom est gardé, et montré encore au lancement suivant.
		return change == null ? null : new ModChange(change.action(), change.id(), name(finding), change.mine(), change.ready());
	}
}
