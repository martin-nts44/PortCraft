package portcraft.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BinaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import portcraft.server.Modrinth.Installed;
import portcraft.server.Modrinth.Target;
import portcraft.server.Modrinth.Version;
import portcraft.server.ServerException.Reason;

/**
 * Laisse entrer des amis qui jouent dans une autre version de Minecraft. La traduction se fait chez l'hôte, avec ViaVersion et ViaBackwards :
 * les amis n'installent rien, et les comptes restent vérifiés. Rien ne traduit le contenu qu'ajoutent des mods : si le monde en a, il faut la
 * même version, et c'est à l'appelant de le contrôler. Lit et écrit des fichiers : hors du fil du jeu.
 */
public final class OtherVersions {
	/** Les noms, en minuscules, des outils de traduction. Ils ne servent que chez l'hôte : voir {@link #hostOnly}. */
	private static final Set<String> HOST_ONLY = Set.of("viaversion", "viabackwards", "viarewind", "viafabric");
	/** Les morceaux que contient ViaFabric, un par famille de versions du jeu. */
	private static final String PART = "viafabric-mc";
	/** Inclus dans Portcraft, il donne leur skin aux joueurs hors ligne depuis le PC de l'hôte. */
	private static final String SKINS = "skinrestorer";

	private static final String VIA_VERSION = "P1OZGk5p";
	private static final String VIA_BACKWARDS = "NpvuJQoq";
	private static final String VIA_FABRIC = "YlKdE5VK";
	/** Avant, ViaFabric n'est plus suivi : les amis les plus récents seraient refusés. */
	private static final String OLDEST_FABRIC = "1.21.11";

	/** 26.4 : le chiffrement de la connexion change, et chaque version y met désormais son propre numéro. */
	private static final int NEW_KEYS = 778;
	/** Avant ce numéro de construction, Paper 26.4.1 n'accepte que le sien. Paper 26.4 n'a jamais été corrigé. */
	private static final int FIXED_PAPER = 73;
	/** Les premiers outils qui suivent ces changements, et ce qui le prouve dans leur fichier : leurs versions d'essai portaient déjà ce numéro. */
	private static final List<Integer> FIXED_VERSION = List.of(5, 13, 3);
	private static final String VERSION_KEYS = "com/viaversion/viaversion/bukkit/providers/PaperKeyExchangeVersionProvider.class";
	private static final List<Integer> FIXED_FABRIC = List.of(0, 4, 22);
	private static final String FABRIC_ACCOUNTS = "com/viaversion/fabric/common/provider/FabricSessionAuthenticationProvider.class";
	private static final String FABRIC_KEYS = "com/viaversion/fabric/common/provider/FabricKeyExchangeVersionProvider.class";

	private static final Pattern NUMBER = Pattern.compile("(\\d{1,6}(?:\\.\\d{1,6}){0,3}).*");
	private static final Pattern BUILD = Pattern.compile("\"currentVersion\"\\s*:\\s*\"([0-9.]+)-(\\d{1,6})\\b");
	private static final Comparator<List<Integer>> ORDER = (one, other) -> {
		for (int i = 0; i < Math.max(one.size(), other.size()); i++) {
			int compared = Integer.compare(i < one.size() ? one.get(i) : 0, i < other.size() ? other.get(i) : 0);
			if (compared != 0) return compared;
		}
		return 0;
	};

	private OtherVersions() {
	}

	/** Vrai pour le nom d'un mod qu'un ami n'a pas besoin d'avoir, même si l'hôte l'a. */
	public static boolean hostOnly(String id) {
		String name = JarInfo.lower(id);
		return HOST_ONLY.contains(name) || name.startsWith(PART) || name.equals(SKINS);
	}

	/** Vrai si ce serveur peut accepter d'autres versions. Ne demande rien au réseau. */
	public static boolean available(SavedServer server) {
		return available(server.kind(), server.brand(), server.gameVersion());
	}

	/** Pareil, pour un serveur pas encore créé. */
	public static boolean available(ServerKind kind, String brand, String gameVersion) {
		if (gameVersion == null || !Modrinth.VERSIONS.contains(gameVersion)) return false;
		return switch (kind) {
			// ViaVersion n'est annoncé que pour Paper et ce qui en descend.
			case PLUGINS -> {
				String name = JarInfo.lower(String.valueOf(brand));
				yield !name.contains("spigot") && !name.contains("bukkit");
			}
			case MODS -> "fabric".equals(Modrinth.loader(brand)) && availableForSolo(gameVersion, false);
			// Un hybride sert à des mods qui ajoutent du contenu.
			case HYBRID, VANILLA -> false;
		};
	}

	/** Vrai si un monde solo ouvert depuis ce jeu peut accepter d'autres versions. Rien n'existe pour NeoForge. */
	public static boolean availableForSolo(String gameVersion, boolean neoForge) {
		return !neoForge && Modrinth.VERSIONS.indexOf(gameVersion) >= Modrinth.VERSIONS.indexOf(OLDEST_FABRIC);
	}

	/** Vrai si tout est en place. Le serveur doit avoir redémarré depuis pour que cela marche. Faux si le dossier ne se lit pas. */
	public static boolean installed(SavedServer server) {
		if (server.kind().plugins()) return names(server.plugins(), true).containsAll(Set.of("viaversion", "viabackwards"));
		return server.kind().mods() && installedForSolo(server.mods());
	}

	/** @param mods le dossier de mods du jeu. Il doit avoir redémarré depuis pour que cela marche. */
	public static boolean installedForSolo(Path mods) {
		// ViaFabric contient déjà ViaVersion.
		return names(mods, false).containsAll(Set.of("viafabric", "viabackwards"));
	}

	private static Set<String> names(Path folder, boolean plugins) {
		Set<String> names = new HashSet<>();
		try {
			for (Path file : JarInfo.jars(folder, false)) names.addAll((plugins ? JarInfo.plugin(file) : JarInfo.mod(file)).names());
		} catch (ServerException e) {
			// L'installation dira mieux ce qui ne va pas.
		}
		return names;
	}

	/** Installe ou met à jour ce qu'il faut. Le serveur doit ensuite redémarrer. Bloquant. */
	public static Installed install(SavedServer server, Progress progress) throws ServerException {
		if (!available(server)) throw nothing(server.brand() + " " + server.gameVersion());
		return install(Target.of(server), server.kind().plugins() ? server.plugins() : server.mods(), progress);
	}

	/**
	 * Installe ou met à jour ce qu'il faut dans le jeu lui-même, qui doit ensuite redémarrer. Bloquant. Échoue avec
	 * {@link Reason#VIA_FABRIC_PLUS} si ce mod est là. Une mise à jour échoue avec {@link Reason#FILES} sous Windows, qui protège les mods
	 * d'un jeu ouvert ; rien n'est alors changé.
	 *
	 * @param mods le dossier de mods du jeu
	 */
	public static Installed installForSolo(Path mods, String gameVersion, Progress progress) throws ServerException {
		if (!availableForSolo(gameVersion, false)) throw nothing("Fabric " + gameVersion);
		if (names(mods, false).contains("viafabricplus")) throw new ServerException(Reason.VIA_FABRIC_PLUS, "ViaFabricPlus est déjà là");
		return install(Target.of(ServerKind.MODS, "Fabric", gameVersion), mods, progress);
	}

	private static Installed install(Target target, Path folder, Progress progress) throws ServerException {
		progress.at(Progress.Step.LOOKING, "ViaVersion");
		List<Version> chosen = new ArrayList<>();
		if (!target.plugins()) {
			// Toutes ses versions utiles sont dites « alpha » : c'est la date qui compte.
			chosen.add(versions(VIA_FABRIC, target, progress).stream().max(Comparator.comparing(Version::published)).orElseThrow(() -> nothing("ViaFabric")));
		}
		chosen.addAll(pair(versions(VIA_VERSION, target, progress), versions(VIA_BACKWARDS, target, progress)).orElseThrow(() -> nothing("ViaVersion")));
		return Modrinth.install(chosen, target, folder, progress);
	}

	/** Celles qui annoncent exactement cette version du jeu : un traducteur qui ne la connaît pas ne sert à rien. */
	private static List<Version> versions(String project, Target target, Progress progress) throws ServerException {
		progress.check();
		return Modrinth.versions(project, target).stream().filter(version -> version.fits(target, target.versions().getFirst())).toList();
	}

	/**
	 * ViaVersion et ViaBackwards doivent porter le même numéro. L'un sort souvent avant l'autre : on prend le numéro le plus récent que les deux
	 * ont, puis leur dernière version de ce numéro, d'essai ou finie, comme le conseillent leurs auteurs.
	 */
	static Optional<List<Version>> pair(List<Version> versions, List<Version> backwards) {
		Map<List<Integer>, Version> others = latest(backwards);
		return latest(versions).descendingMap().entrySet().stream().filter(each -> others.containsKey(each.getKey())).findFirst()
				.map(each -> List.of(each.getValue(), others.get(each.getKey())));
	}

	/** La dernière version publiée sous chaque numéro. */
	private static NavigableMap<List<Integer>, Version> latest(List<Version> versions) {
		NavigableMap<List<Integer>, Version> latest = new TreeMap<>(ORDER);
		for (Version version : versions) {
			List<Integer> number = number(version.label());
			if (!number.isEmpty()) latest.merge(number, version, BinaryOperator.maxBy(Comparator.comparing(Version::published)));
		}
		return latest;
	}

	/** Le début chiffré d'un numéro de version : 5, 13 et 3 pour « 5.13.3-SNAPSHOT+1180 ». Vide s'il n'en a pas. */
	private static List<Integer> number(String version) {
		Matcher matcher = NUMBER.matcher(version);
		if (!matcher.matches()) return List.of();
		return Pattern.compile("\\.").splitAsStream(matcher.group(1)).map(Integer::valueOf).toList();
	}

	/** Retire ces outils, rangés dans « portcraft-corbeille ». Le serveur doit être arrêté. Renvoie les noms des fichiers retirés. */
	public static List<String> remove(SavedServer server) throws ServerException {
		return server.kind().plugins() ? remove(server.plugins(), true) : remove(server.mods(), false);
	}

	/** Pareil dans le jeu lui-même. Sous Windows, échoue avec {@link Reason#FILES} tant que le jeu emploie ces fichiers ; rien n'est alors changé. */
	public static List<String> removeForSolo(Path mods) throws ServerException {
		return remove(mods, false);
	}

	private static List<String> remove(Path folder, boolean plugins) throws ServerException {
		Set<Path> removed = useless(folder, plugins).keySet();
		if (removed.isEmpty()) return List.of();
		try (Placement placement = new Placement(folder)) {
			placement.commit(removed);
		}
		return removed.stream().map(file -> file.getFileName().toString()).toList();
	}

	/** Les autres mods que {@link #remove(SavedServer)} emporterait, à dire avant : sans ces outils, ils empêchent de démarrer. Vide si le dossier ne se lit pas. */
	public static List<String> alsoRemoved(SavedServer server) {
		return server.kind().plugins() ? List.of() : alsoRemovedForSolo(server.mods());
	}

	/** Pareil, pour {@link #removeForSolo}. */
	public static List<String> alsoRemovedForSolo(Path mods) {
		try {
			List<String> names = new ArrayList<>();
			useless(mods, false).forEach((file, info) -> {
				if (Collections.disjoint(info.names(), HOST_ONLY)) names.add(info.name().isEmpty() ? file.getFileName().toString() : info.name());
			});
			names.sort(String.CASE_INSENSITIVE_ORDER);
			return names;
		} catch (ServerException e) {
			return List.of();
		}
	}

	/** Ces outils, et ce qui ne sert plus à rien sans eux. */
	private static Map<Path, JarInfo> useless(Path folder, boolean plugins) throws ServerException {
		Map<Path, JarInfo> left = new TreeMap<>();
		for (Path file : JarInfo.jars(folder, false)) left.put(file, plugins ? JarInfo.plugin(file) : JarInfo.mod(file));
		Set<String> gone = new HashSet<>(HOST_ONLY);
		Map<Path, JarInfo> removed = new LinkedHashMap<>();
		boolean changed;
		do {
			changed = false;
			for (Map.Entry<Path, JarInfo> each : left.entrySet()) {
				if (removed.containsKey(each.getKey())) continue;
				JarInfo info = each.getValue();
				// Un plugin qui en dépendait s'éteint, sans plus. Un mod, lui, empêcherait de démarrer : il part avec.
				boolean useless = !Collections.disjoint(info.names(), HOST_ONLY)
						|| !plugins && info.depends().stream().anyMatch(name -> gone.contains(JarInfo.lower(name)));
				if (!useless) continue;
				removed.put(each.getKey(), info);
				gone.addAll(info.names());
				changed = true;
			}
		} while (changed);
		return removed;
	}

	/**
	 * Ce qu'on peut promettre aux amis, parmi ce que {@link Protocols#accepted} a trouvé. Autour de 26.4, un outil ou un serveur trop ancien
	 * annonce des versions dont il refuse ensuite les joueurs, sans que rien ne le montre avant : dans le doute, elles sont retirées.
	 */
	public static List<Integer> promised(SavedServer server, List<Integer> accepted) {
		if (!server.kind().plugins()) return server.kind().mods() ? promisedForSolo(server.mods(), server.gameVersion(), accepted) : accepted;
		int own = Protocols.of(server.gameVersion());
		return kept(accepted, own, true, own > NEW_KEYS && paperBuild(server) >= FIXED_PAPER && has(server.plugins(), "viaversion", FIXED_VERSION, VERSION_KEYS));
	}

	/** Pareil, pour un monde solo ouvert avec les mods de ce dossier. */
	public static List<Integer> promisedForSolo(Path mods, String gameVersion, List<Integer> accepted) {
		return kept(accepted, Protocols.of(gameVersion), has(mods, "viafabric", FIXED_FABRIC, FABRIC_ACCOUNTS), has(mods, "viafabric", FIXED_FABRIC, FABRIC_KEYS));
	}

	/**
	 * @param crosses vrai si un joueur d'avant 26.4 peut entrer après, et l'inverse
	 * @param signs vrai si 26.4 et 26.4.1 peuvent se mélanger
	 */
	private static List<Integer> kept(List<Integer> accepted, int own, boolean crosses, boolean signs) {
		if (own == Protocols.UNKNOWN) return accepted.stream().filter(other -> other < NEW_KEYS).toList();
		return accepted.stream().filter(other -> {
			if (other == own || other < NEW_KEYS && own < NEW_KEYS) return true;
			return other >= NEW_KEYS && own >= NEW_KEYS ? signs : crosses;
		}).toList();
	}

	/** Paper l'écrit à chaque démarrage, comme « 26.4.1-88-9268682 (MC: 26.4.1) ». Zéro s'il est inconnu : ce n'est peut-être pas Paper. */
	private static int paperBuild(SavedServer server) {
		if (!"Paper".equalsIgnoreCase(server.brand())) return 0;
		try {
			Matcher build = BUILD.matcher(Files.readString(server.directory().resolve("version_history.json")));
			return build.find() && build.group(1).equals(server.gameVersion()) ? Integer.parseInt(build.group(2)) : 0;
		} catch (IOException e) {
			return 0;
		}
	}

	/** Vrai si cet outil est là, de cette version ou d'une plus récente. */
	private static boolean has(Path folder, String id, List<Integer> first, String proof) {
		try {
			for (Addons.Addon addon : Addons.list(folder)) {
				if (!addon.enabled() || !addon.id().equalsIgnoreCase(id)) continue;
				int compared = ORDER.compare(number(addon.version()), first);
				if (compared != 0) return compared > 0;
				try (Jar jar = Jar.open(addon.file())) {
					return jar != null && jar.has(proof);
				}
			}
		} catch (ServerException e) {
			// Dans le doute, mieux vaut ne rien promettre.
		}
		return false;
	}

	private static ServerException nothing(String what) {
		return new ServerException(Reason.NOT_AVAILABLE, "autres versions : rien pour " + what);
	}
}
