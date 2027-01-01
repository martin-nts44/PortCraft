package portcraft.mods;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import portcraft.agent.AgentJar;
import portcraft.agent.ModSwap;
import portcraft.mods.ModChange.Action;
import portcraft.server.ModCatalog;
import portcraft.server.ModJar;
import portcraft.server.ServerException;
import portcraft.server.ServerException.Reason;

/**
 * Les changements acceptés par le joueur, contrôlés d'avance, à faire quand son jeu sera fermé. Lit et écrit des fichiers : hors du fil du
 * jeu. Rien ne bouge dans {@code mods} avant la fin du jeu.
 */
public final class ModPlan {
	/** Un fichier à déplacer. Aucun nom ni chemin n'y vient de la fiche de l'hôte. */
	public record Move(Action action, String id, String name, Path from, Path to, long size, String sha512) {
	}

	public enum Trouble {
		/** Il a besoin d'un autre mod, qui manquerait. */
		NEEDS,
		/** Il a besoin d'un autre mod dans une autre version. */
		WRONG_VERSION,
		/** Il refuse de tourner avec un autre mod. */
		CLASH,
		/** Le même mod serait là deux fois. */
		TWICE
	}

	/** Ce qui empêcherait le jeu de démarrer. */
	public record Problem(Trouble trouble, String id, String name, String other) {
	}

	public enum Why {
		/** Le fichier n'est plus là. */
		GONE,
		/** Le fichier a été remplacé par un autre. */
		CHANGED,
		/** Un autre fichier a pris sa place. */
		TAKEN,
		/** Un mod ajouté ou changé depuis ne marcherait plus. */
		NEEDED
	}

	/** Ce qu'un retour en arrière laisse tel quel. */
	public record Left(String name, Why why) {
	}

	private static final String JAR = ".jar";
	private static final String DISABLED = ".disabled";
	/** Le chargeur, le jeu et ce qu'ils apportent toujours. */
	private static final Set<String> PLATFORM = Set.of("minecraft", "java", "fabricloader", "fabric-loader", "quilt_loader", "neoforge", "forge", "mixinextras");
	private static final String PORTCRAFT = "portcraft";
	/** Laissée libre sur le disque : le jeu en a besoin pour enregistrer ses mondes. */
	private static final long SPARE_ROOM = 256L * 1024 * 1024;
	private static final Set<String> UNWANTED = Set.of("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS", "CLASSPATH");

	private final Path mods;
	private final String friend;
	private final String loader;
	private final List<Move> moves;
	/** Les numéros des changements que celui-ci défait. */
	private final List<Integer> undoes;
	private final List<Left> left;
	/** Un plan déjà écrit, coupé en plein travail, ou {@code null}. */
	private final Path started;
	/** Le plan que le programme séparé attend de pouvoir faire, ou {@code null}. */
	private volatile Path given;

	private ModPlan(Path mods, String friend, String loader, List<Move> moves, List<Integer> undoes, List<Left> left, Path started) {
		this.mods = mods;
		this.friend = friend;
		this.loader = loader;
		this.moves = List.copyOf(moves);
		this.undoes = List.copyOf(undoes);
		this.left = List.copyOf(left);
		this.started = started;
	}

	/** Ce que Portcraft ne change jamais : lui-même, le jeu et son chargeur. */
	public static boolean untouchable(String id) {
		String name = id.toLowerCase(Locale.ROOT);
		return PLATFORM.contains(name) || name.equals(PORTCRAFT);
	}

	/** Où télécharger les mods en attendant la fin du jeu. Ceux que l'on retire ensuite y reviennent : ils resserviront. */
	public static Path waiting(Path work) {
		return work.resolve("attente");
	}

	/**
	 * Le changement qui règle cette différence, ou {@code null} si aucun fichier de {@code mods} n'est en cause.
	 *
	 * @param ready le fichier de l'hôte, déjà téléchargé, ou {@code null} s'il n'en faut pas
	 */
	public static ModChange change(Finding finding, Path ready) {
		Path mine = finding.mine() == null ? null : finding.mine().file();
		Action action = finding.onlyAsleep() ? Action.ENABLE : switch (finding.kind()) {
			case DISABLED -> Action.ENABLE;
			case EXTRA -> Action.DISABLE;
			case MISSING, OTHER_VERSION, ADVISED -> mine == null ? Action.INSTALL : Action.REPLACE;
			case SETTINGS, BLOCK_STATES -> null;
		};
		boolean download = action == Action.INSTALL || action == Action.REPLACE;
		if (action == null || (download ? ready : mine) == null) return null;
		return new ModChange(action, finding.id(), finding.name(), mine, download ? ready : null);
	}

	/** Le chargeur est deviné d'après le dossier, et sa version n'est pas contrôlée : la forme complète est plus sûre. */
	public static ModPlan of(List<ModChange> changes, Path mods, String friend) throws ServerException {
		return of(changes, mods, friend, guess(mods), Map.of());
	}

	/**
	 * Prépare ces changements. Échoue avec {@link Reason#MODS_CLASH} si le jeu ne démarrait plus ensuite : {@link #problems} dit pourquoi.
	 *
	 * @param friend le nom de l'hôte, pour le rappeler plus tard
	 * @param provided ce qui est là sans être dans {@code mods}, avec sa version : « minecraft », « java », « fabricloader » ou « neoforge »
	 */
	public static ModPlan of(List<ModChange> changes, Path mods, String friend, String loader, Map<String, String> provided) throws ServerException {
		Path folder = mods.toAbsolutePath().normalize();
		List<Move> moves = moves(changes, folder, loader);
		List<Problem> problems = clashes(folder, moves, loader, provided);
		if (!problems.isEmpty()) throw new ServerException(Reason.MODS_CLASH, problems.toString());
		checkRoom(folder, moves, SPARE_ROOM);
		return new ModPlan(folder, clean(friend), loader, moves, List.of(), List.of(), null);
	}

	/**
	 * Remplace Portcraft par sa version suivante. Partout ailleurs, il refuse de se changer lui-même.
	 *
	 * @param mine son jar actuel
	 * @param ready le nouveau, déjà téléchargé et contrôlé
	 * @param version celle que le nouveau doit annoncer
	 */
	public static ModPlan update(Path mine, Path ready, String version, Path mods, String loader, Map<String, String> provided) throws ServerException {
		Path folder = mods.toAbsolutePath().normalize();
		Path old = mine.toAbsolutePath().normalize();
		Path next = ready.toAbsolutePath().normalize();
		// Certains lanceurs rangent les mods ailleurs, et remettraient l'ancien.
		if (!folder.equals(old.getParent())) throw refused(old.getFileName() + " n'est pas dans le dossier des mods");
		if (!read(old, loader).mods().containsKey(PORTCRAFT)) throw refused(old.getFileName() + " n'est pas Portcraft");
		if (!version.equals(read(next, loader).mods().get(PORTCRAFT))) throw refused(next.getFileName() + " n'est pas Portcraft " + version + " pour " + loader);
		checkWritable(folder);
		Set<String> taken = new HashSet<>();
		for (Path file : files(folder)) taken.add(lower(file));
		ModChange change = new ModChange(Action.REPLACE, PORTCRAFT, "Portcraft", old, next);
		List<Move> moves = List.of(move(change, old, folder.resolve(free(old.getFileName() + DISABLED, taken))),
				move(change, next, folder.resolve(free(next.getFileName().toString(), taken))));
		List<Problem> problems = clashes(folder, moves, loader, provided);
		if (!problems.isEmpty()) throw new ServerException(Reason.MODS_CLASH, problems.toString());
		checkRoom(folder, moves, SPARE_ROOM);
		return new ModPlan(folder, "", loader, moves, List.of(), List.of(), null);
	}

	/** Ce qui empêcherait le jeu de démarrer après ces changements, sans compter ce qui n'allait déjà pas avant. Vide si tout va bien. */
	public static List<Problem> problems(List<ModChange> changes, Path mods, String loader, Map<String, String> provided) throws ServerException {
		Path folder = mods.toAbsolutePath().normalize();
		return clashes(folder, moves(changes, folder, loader), loader, provided);
	}

	/** Un retour en arrière, préparé par {@link ModJournal}. */
	static ModPlan undo(Path mods, String friend, String loader, List<Move> moves, List<Integer> undoes, List<Left> left) throws ServerException {
		// Remettre ses mods doit rester possible sur un disque presque plein.
		checkRoom(mods, moves, 0);
		return new ModPlan(mods, friend, loader, moves, undoes, left, null);
	}

	/** Un plan coupé en plein travail : le même programme sait le finir ou tout remettre. */
	static ModPlan resume(Path started, Path mods, String friend, String loader, List<Move> moves) {
		return new ModPlan(mods, friend, loader, moves, List.of(), List.of(), started);
	}

	/** Les fichiers qui changeront de place. */
	public List<Move> moves() {
		return moves;
	}

	/** Pour un retour en arrière : ce qui restera tel quel, et pourquoi. */
	public List<Left> left() {
		return left;
	}

	/** Vrai s'il n'y a rien à déplacer : inutile de fermer le jeu, {@link #runAfterGame} note seulement que c'est fini. */
	public boolean isEmpty() {
		return moves.isEmpty() && started == null;
	}

	/** Pareil, avec une fenêtre dans la langue de ce PC. */
	public void runAfterGame(Path java, Path work) throws ServerException {
		runAfterGame(java, work, Locale.getDefault().getLanguage().equals("fr"));
	}

	/**
	 * Lance le programme qui fera ces changements quand le jeu sera fermé. À appeler juste avant de le fermer : au bout de cinq minutes, il
	 * abandonne sans rien changer. Échoue avec {@link Reason#MODS_HALF_DONE} si un changement coupé doit d'abord être fini : voir
	 * {@link ModJournal#retry}.
	 *
	 * @param java voir {@link portcraft.server.RunningServer#java()}
	 * @param work dossier de Portcraft pour les mods d'un ami
	 * @param french la langue de la petite fenêtre qu'il montre à la fin
	 */
	public void runAfterGame(Path java, Path work, boolean french) throws ServerException {
		start(java, work, french ? "fr" : "en", ProcessHandle.current(), List.of());
	}

	/** Pareil, mais sans rien montrer : pour un changement que le joueur n'a pas à attendre. */
	public void runQuietlyAfterGame(Path java, Path work) throws ServerException {
		start(java, work, "-", ProcessHandle.current(), List.of());
	}

	/** Après {@link #runAfterGame}, si le jeu reste finalement ouvert : le programme séparé ne fera rien, même quand il se fermera. Écrit un fichier. */
	public void cancel() throws ServerException {
		Path plan = given;
		if (plan == null) return;
		try {
			ModSwap.cancel(plan);
		} catch (IOException e) {
			throw failure(plan, e);
		}
	}

	/** @param language « - » pour ne rien montrer */
	Process start(Path java, Path work, String language, ProcessHandle game, List<String> options) throws ServerException {
		try {
			Path plan = given = started != null ? started : write(work);
			if (moves.isEmpty()) {
				new ModSwap(plan).run();
				return null;
			}
			List<String> command = new ArrayList<>(List.of(java.toString(), "-Xmx64m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1"));
			command.addAll(options);
			// Des chemins courts, à partir du dossier de travail : Java lit mal ses arguments si le nom du dossier sort de l'alphabet de Windows.
			command.addAll(List.of("-cp", AgentJar.installSwap(work).getFileName().toString(), ModSwap.class.getName(),
					plan.getParent().getFileName() + "/" + plan.getFileName(), Long.toString(game.pid()), Long.toString(game.info().startInstant().map(Instant::toEpochMilli).orElse(0L)), language));
			ProcessBuilder builder = new ProcessBuilder(command).directory(work.toFile());
			builder.environment().keySet().removeIf(name -> UNWANTED.contains(name.toUpperCase(Locale.ROOT)));
			// Un flux partagé ferait croire au lanceur que le jeu tourne encore.
			Process process = builder.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
			process.getOutputStream().close();
			ModJournal.running(plan, process.toHandle());
			return process;
		} catch (IOException e) {
			throw failure(work, e);
		}
	}

	Path write(Path work) throws IOException {
		int number = ModJournal.next(work);
		List<String[]> lines = new ArrayList<>();
		lines.add(new String[] { "mods", mods.toString() });
		lines.add(new String[] { "friend", friend });
		lines.add(new String[] { "loader", loader });
		if (!undoes.isEmpty()) lines.add(Stream.concat(Stream.of("undoes"), undoes.stream().map(String::valueOf)).toArray(String[]::new));
		for (Left each : left) lines.add(new String[] { "left", each.name, each.why.name() });
		for (Move move : moves) {
			lines.add(new String[] { "move", move.action.name(), move.id, move.name, Long.toString(move.size), move.sha512, move.from.toString(),
					move.to.toString() });
		}
		Path plan = ModSwap.plan(work, number);
		ModSwap.write(plan, lines);
		return plan;
	}

	private static List<Move> moves(List<ModChange> changes, Path folder, String loader) throws ServerException {
		Set<String> taken = new HashSet<>();
		for (Path file : files(folder)) taken.add(lower(file));
		checkWritable(folder);
		List<Move> moves = new ArrayList<>();
		Set<Path> used = new HashSet<>();
		for (ModChange change : changes) {
			boolean leaves = change.action() == Action.DISABLE || change.action() == Action.REPLACE;
			boolean arrives = change.action() == Action.INSTALL || change.action() == Action.REPLACE;
			if (change.action() != Action.INSTALL && change.mine() == null || arrives && change.ready() == null) throw refused(change.id() + " : fichier absent");
			if (change.action() != Action.INSTALL) {
				Path mine = change.mine().toAbsolutePath().normalize();
				String name = mine.getFileName().toString();
				if (!folder.equals(mine.getParent()) || !isMod(name)) throw refused(name + " n'est pas dans le dossier des mods");
				checkIdentity(mine, change.id(), loader, true);
				if (!used.add(mine)) throw refused(name + " est là deux fois");
				if (leaves && !isDisabled(name)) moves.add(move(change, mine, folder.resolve(free(name + DISABLED, taken))));
				if (change.action() == Action.ENABLE && isDisabled(name)) {
					moves.add(move(change, mine, folder.resolve(free(name.substring(0, name.length() - DISABLED.length()), taken))));
				}
			}
			if (arrives) {
				Path ready = change.ready().toAbsolutePath().normalize();
				String name = ready.getFileName().toString();
				if (folder.equals(ready.getParent()) || !safe(name)) throw refused(name + " : nom ou emplacement refusé");
				checkIdentity(ready, change.id(), loader, false);
				if (!used.add(ready)) throw refused(name + " est là deux fois");
				moves.add(move(change, ready, folder.resolve(free(name, taken))));
			}
		}
		return moves;
	}

	private static Move move(ModChange change, Path from, Path to) throws ServerException {
		try {
			return new Move(change.action(), change.id(), clean(change.name()), from, to, Files.size(from), ModCatalog.hash(from));
		} catch (IOException e) {
			throw failure(from, e);
		}
	}

	/** Ce que dit le fichier lui-même compte, et non ce que l'on en a dit. */
	private static void checkIdentity(Path file, String id, String loader, boolean mine) throws ServerException {
		ModJar jar = Files.isRegularFile(file) ? read(file, loader) : null;
		String name = file.getFileName().toString();
		// Certains fichiers, comme Kotlin for Forge, ne sont qu'une boîte : le mod est dans un fichier qu'ils contiennent.
		if (jar == null || !jar.has(id)) throw refused(name + " ne contient pas le mod " + id + (mine ? "" : " pour " + loader));
		if (jar.has(PORTCRAFT) || jar.mods().keySet().stream().anyMatch(ModPlan::untouchable)) throw refused(name + " : Portcraft et le chargeur ne changent pas");
	}

	/** Avec Sinytra Connector, NeoForge charge aussi des mods de Fabric. Il ne leur reste alors qu'une condition : l'avoir. */
	static ModJar read(Path file, String loader) {
		ModJar jar = ModJar.read(file, loader);
		if (!loader.equals("neoforge") || !jar.inside().isEmpty()) return jar;
		ModJar fabric = ModJar.read(file, "fabric");
		if (fabric.mods().isEmpty()) return jar;
		ModJar.Need connector = new ModJar.Need(fabric.mods().keySet().iterator().next(), ModJar.Kind.REQUIRED, "connector", List.of(), false);
		return new ModJar(fabric.name(), fabric.mods(), fabric.inside(), List.of(connector));
	}

	/** Compare le futur dossier au dossier actuel. Un défaut déjà là ne vient pas de ces changements, et le jeu démarre quand même. */
	static List<Problem> clashes(Path folder, Collection<Move> moves, String loader, Map<String, String> provided) throws ServerException {
		Map<Path, ModJar> before = new LinkedHashMap<>();
		for (Path file : files(folder)) if (!isDisabled(lower(file))) before.put(file, read(file, loader));
		Map<Path, ModJar> after = new LinkedHashMap<>(before);
		for (Move move : moves) after.remove(move.from);
		for (Move move : moves) {
			if (folder.equals(move.to.getParent()) && !isDisabled(lower(move.to))) after.put(move.to, read(move.from, loader));
		}
		Set<Problem> problems = new LinkedHashSet<>(clashes(after.values(), provided));
		problems.removeAll(clashes(before.values(), provided));
		return List.copyOf(problems);
	}

	private static List<Problem> clashes(Collection<ModJar> jars, Map<String, String> provided) {
		Map<String, List<String>> present = new LinkedHashMap<>();
		provided.forEach((id, version) -> present.computeIfAbsent(id, key -> new ArrayList<>()).add(version));
		if (provided.containsKey("neoforge") && "1.21.1".equals(provided.get("minecraft"))) {
			// En 1.21.1, NeoForge accepte aussi les mods qui n'annoncent que la 1.21, comme JEI et Iris : c'est écrit dans son VersionSupportMatrix.
			present.get("minecraft").add("1.21");
			present.get("neoforge").add("21.0.166");
		}
		for (ModJar jar : jars) jar.inside().forEach((id, version) -> present.computeIfAbsent(id, key -> new ArrayList<>()).add(version));
		List<Problem> problems = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (ModJar jar : jars) {
			for (String id : jar.mods().keySet()) if (!seen.add(id)) problems.add(new Problem(Trouble.TWICE, id, jar.name(), id));
			for (ModJar.Need need : jar.needs()) {
				List<String> versions = present.get(need.id());
				if (versions == null && PLATFORM.contains(need.id())) continue;
				boolean broken = versions == null ? need.broken(null) : versions.stream().allMatch(need::broken);
				if (!broken) continue;
				Trouble trouble = need.kind() == ModJar.Kind.FORBIDDEN ? Trouble.CLASH : versions == null ? Trouble.NEEDS : Trouble.WRONG_VERSION;
				problems.add(new Problem(trouble, need.by(), jar.name(), need.id()));
			}
		}
		return problems;
	}

	/** Le chargeur le plus fréquent parmi les mods qui n'en acceptent qu'un. */
	private static String guess(Path mods) throws ServerException {
		Map<String, Integer> counts = new LinkedHashMap<>(Map.of("fabric", 0));
		for (Path file : files(mods)) {
			String loader = ModJar.loader(file);
			if (loader != null) counts.merge(loader, 1, Integer::sum);
		}
		return counts.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
	}

	/** Les mods de ce dossier, activés ou non. */
	static List<Path> files(Path folder) throws ServerException {
		List<Path> all = new ArrayList<>();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
			for (Path file : files) if (isMod(lower(file)) && Files.isRegularFile(file)) all.add(file);
		} catch (DirectoryIteratorException e) {
			throw failure(folder, e.getCause());
		} catch (IOException e) {
			throw failure(folder, e);
		}
		all.sort(null);
		return all;
	}

	/** Un essai vaut mieux qu'une question : Windows répond souvent oui à tort. */
	private static void checkWritable(Path folder) throws ServerException {
		try {
			Files.delete(Files.createTempFile(folder, "portcraft-", ".part"));
		} catch (IOException e) {
			throw failure(folder, e);
		}
	}

	/** @param spare à laisser libre en plus */
	private static void checkRoom(Path mods, List<Move> moves, long spare) throws ServerException {
		Map<Path, Long> arriving = new LinkedHashMap<>();
		for (Move move : moves) if (!move.from.getParent().equals(move.to.getParent())) arriving.merge(move.to.getParent(), move.size, Long::sum);
		for (Map.Entry<Path, Long> each : arriving.entrySet()) {
			// Un dossier d'attente effacé sera recréé à côté.
			Path folder = Files.isDirectory(each.getKey()) ? each.getKey() : mods;
			try {
				if (Files.getFileStore(folder).getUsableSpace() < each.getValue() + spare) {
					throw new ServerException(Reason.DISK_FULL, folder.getFileName().toString());
				}
			} catch (IOException e) {
				throw failure(folder, e);
			}
		}
	}

	/** Ce nom, ou le même suivi d'un numéro. Il devient pris. */
	private static String free(String name, Set<String> taken) {
		int dot = name.toLowerCase(Locale.ROOT).lastIndexOf(JAR);
		String free = name;
		for (int i = 2; !taken.add(free.toLowerCase(Locale.ROOT)); i++) free = name.substring(0, dot) + " (" + i + ")" + name.substring(dot);
		return free;
	}

	/** Ce nom vient d'un site ou d'un navigateur. */
	static boolean safe(String name) {
		return name.length() <= 150 && name.matches("(?i)[^/\\\\:*?\"<>|\\p{C}. ][^/\\\\:*?\"<>|\\p{C}]*\\.jar") && !name.contains("..")
				// Des noms que Windows garde pour lui.
				&& !name.matches("(?i)(con|prn|aux|nul|com\\d|lpt\\d)\\..*");
	}

	static boolean isMod(String name) {
		String lower = name.toLowerCase(Locale.ROOT);
		return lower.endsWith(JAR) || lower.endsWith(JAR + DISABLED);
	}

	static boolean isDisabled(String name) {
		return name.toLowerCase(Locale.ROOT).endsWith(DISABLED);
	}

	private static String lower(Path file) {
		return file.getFileName().toString().toLowerCase(Locale.ROOT);
	}

	private static String clean(String text) {
		return Bounds.clean(text, Bounds.NAME);
	}

	private static ServerException refused(String detail) {
		return new ServerException(Reason.FILES, detail);
	}

	static ServerException failure(Path file, IOException e) {
		return e instanceof ServerException known ? known : new ServerException(Reason.FILES, file.getFileName() + " : " + e, e);
	}
}
