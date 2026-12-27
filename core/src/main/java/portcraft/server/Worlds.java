package portcraft.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import portcraft.core.Accounts;
import portcraft.server.Progress.Step;
import portcraft.server.ServerException.Reason;

/** Passe un monde du solo au serveur, et l'inverse. Toujours par copie : l'original ne change jamais. Bloquant. */
public final class Worlds {
	private static final String BACKUPS = "sauvegardes";
	/** Le monde lui-même, dans le dossier d'attente. */
	private static final String MAIN = "monde";
	/** Combien de copies de secours garder. */
	public static final int KEPT = 5;
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

	/** Minecraft relit le second si le premier est abîmé. */
	private static final List<String> LEVELS = List.of("level.dat", "level.dat_old");
	/** Où attendent les mondes en cours de copie. Le jeu ne regarde que les dossiers posés juste dans « saves » : il ne les montre jamais. */
	private static final String WAITING = ".portcraft";
	/** La liste des amis et des bannis de Portcraft : dans la sauvegarde en solo, à la racine pour un serveur. */
	private static final String BOOK = "portcraft.json";
	/** Les réglages d'un monde solo que Portcraft garde lui-même. */
	private static final String CHOICES = "portcraft-reglages.json";

	/** La version des données de la 1.21.9 : les combats et les blocs de commande y deviennent des règles du monde. */
	private static final int RULES_IN_WORLD = 4554;
	/** La version des données à partir de laquelle un monde est rangé autrement. */
	private static final int NEW_LAYOUT = 4772;
	private static final String NEW_LAYOUT_GAME = "26.1";
	/** Depuis 26.1 : les données du monde entier, et celles de sa première dimension. */
	private static final String COMMON = "data/minecraft/";
	private static final String DIMENSIONS = "dimensions/minecraft/";
	private static final String OVERWORLD = DIMENSIONS + "overworld/" + COMMON;
	/** Sans ce fichier, le jeu continue avec une graine tirée au hasard : les nouveaux terrains ne se raccordent plus. */
	private static final String SEED = "world_gen_settings.dat";
	/** Paper garde ces fichiers dans chaque dimension ; partout ailleurs, il n'y en a qu'un pour tout le monde. */
	private static final Set<String> SHARED = Set.of(SEED, "game_rules.dat", "weather.dat", "world_clocks.dat", "scheduled_events.dat", "wandering_trader.dat");
	/** Il relirait ces copies au retour, plutôt que les valeurs changées en solo. */
	private static final Pattern PAPER_ONLY = Pattern.compile("dimensions/.+/data/(?:minecraft/(?:world_gen_settings|game_rules|weather|world_clocks"
			+ "|scheduled_events|wandering_trader)|paper/level_overrides)\\.dat");

	private static final Set<String> VANILLA = Set.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end");
	private static final Pattern DIMENSION = Pattern.compile("([a-z0-9_.-]+):([a-z0-9_.-]+(?:/[a-z0-9_.-]+)*)");
	private static final Pattern CONTAINER = Pattern.compile("(?m)^\\s+world-container:[ \\t]*(?:'([^'\\r\\n]*)'|\"([^\"\\r\\n]*)\"|([^#\\r\\n]*))");
	/** Au-delà, ce fichier n'est pas un réglage. */
	private static final int MAX_CONFIG = 1024 * 1024;

	private static final List<String> DIFFICULTIES = List.of("peaceful", "easy", "normal", "hard");
	private static final List<String> MODES = List.of("survival", "creative", "adventure", "spectator");

	private static final int MAX_FOLDER_NAME = 64;
	/** Windows refuse ces noms, quel que soit le dossier et même suivis d'une extension. */
	private static final Pattern RESERVED = Pattern.compile("(?i)(?:con|prn|aux|nul|clock\\$|conin\\$|conout\\$|(?:com|lpt)[0-9¹²³])(?:\\..*)?");

	private Worlds() {
	}

	/** L'hôte : son pseudo et l'identifiant de son compte. */
	public record Host(String name, UUID account) {
		/** Celui que lui donne un serveur qui ne vérifie pas les comptes. */
		UUID offline() {
			return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
		}
	}

	/**
	 * La sauvegarde solo à créer.
	 *
	 * @param saves le dossier « saves » du jeu
	 * @param names les noms à lui donner, du préféré au dernier : le premier qu'aucun monde solo ne porte déjà est pris
	 * @param host {@code null} s'il est inconnu : le monde le prendra alors pour un nouveau si le serveur ne vérifiait pas les comptes
	 * @param dataVersion celle de ce jeu, ou -1 si elle est inconnue. Voir {@link #dataVersion(InputStream)}
	 * @param unused vrai pour prendre, dans {@link #doubled}, les dimensions que le serveur n'utilise pas
	 */
	public record Solo(Path saves, List<String> names, Host host, int dataVersion, boolean unused) {
	}

	/**
	 * Où un serveur range son monde.
	 *
	 * @param container le dossier du serveur, sauf réglage contraire de Paper
	 * @param level le réglage {@code level-name}
	 */
	private record Home(Path container, String level) {
		Path world() {
			return container.resolve(level);
		}

		/** Le dossier à part de cette dimension. */
		Path of(Dimension dimension) {
			return container.resolve(level + "_" + dimension.suffix);
		}

		Path outside(Dimension dimension) {
			return of(dimension).resolve(dimension.path);
		}

		Path inside(Dimension dimension) {
			return world().resolve(dimension.path);
		}
	}

	/**
	 * Une dimension d'avant 26.1. Paper, Spigot et leurs proches la gardent dans un dossier à part, comme {@code world_nether/DIM-1}.
	 *
	 * @param path sa place dans un monde solo
	 */
	private record Dimension(String suffix, String path) {
		static final Dimension NETHER = new Dimension("nether", "DIM-1");
		static final Dimension END = new Dimension("the_end", "DIM1");
	}

	// ---- Pour les écrans ----

	/** La place que prend ce dossier, en octets. Zéro s'il n'existe pas. */
	public static long size(Path folder) throws ServerException {
		long[] total = {0};
		try {
			Files.walkFileTree(folder, new SimpleFileVisitor<>() {
				@Override
				public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
					return attributes.isOther() && !directory.equals(folder) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
					total[0] += attributes.size();
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException {
					// Un serveur qui tourne remplace sans cesse ses fichiers.
					if (failure instanceof NoSuchFileException) return FileVisitResult.CONTINUE;
					throw failure;
				}
			});
		} catch (IOException e) {
			throw new ServerException(Reason.FILES, e.toString(), e);
		}
		return total[0];
	}

	/**
	 * Faux si le serveur n'a pas encore de monde : il en créera un à son premier lancement, ou recevra celui d'une survie. Vrai si on ne
	 * peut pas le savoir : ce que le joueur tentera ensuite en dira la raison.
	 */
	public static boolean hasWorld(SavedServer server) {
		try {
			return !isEmpty(home(server).world());
		} catch (IOException e) {
			return true;
		}
	}

	/** La version des données d'un monde, qui augmente à chaque version de Minecraft. -1 si elle est inconnue. */
	public static int dataVersion(Path world) {
		try {
			return (int) Nbt.number(level(world).data, "DataVersion", -1);
		} catch (IOException e) {
			return -1;
		}
	}

	/** La version des données que connaît un serveur. -1 si elle est inconnue, par exemple avant son premier lancement. */
	public static int dataVersion(SavedServer server) {
		List<String> jars = new ArrayList<>(server.launch().program().stream().filter(argument -> argument.endsWith(".jar")).toList());
		// Fabric, Quilt et NeoForge se lancent par un autre fichier que le serveur de Mojang.
		for (String loader : List.of("fabric", "quilt")) {
			Properties launcher = new Properties();
			try {
				launcher.load(new StringReader(config(server.directory().resolve(loader + "-server-launcher.properties"))));
			} catch (IOException | IllegalArgumentException e) {
				// Le nom habituel convient peut-être.
			}
			jars.add(launcher.getProperty("serverJar", "server.jar"));
		}
		String game = server.gameVersion();
		if (game != null) {
			jars.add(".fabric/server/" + game + "-server.jar");
			jars.add("libraries/net/minecraft/server/" + game + "/server-" + game + ".jar");
			jars.add("versions/" + game + "/server-" + game + ".jar");
		}
		for (String jar : jars) {
			try {
				int version = declared(server.directory().resolve(jar));
				if (version > 0) return version;
			} catch (ServerException | InvalidPathException e) {
				// Un autre fichier le dira peut-être.
			}
		}
		return -1;
	}

	/** La même, d'après le fichier version.json que tout jeu contient. */
	public static int dataVersion(InputStream versionJson) {
		try (InputStream in = versionJson) {
			return in == null ? -1 : declared(new String(in.readNBytes(MAX_CONFIG), StandardCharsets.UTF_8));
		} catch (IOException e) {
			return -1;
		}
	}

	private static int declared(Path file) throws ServerException {
		if (!Files.isRegularFile(file)) return -1;
		try (Jar jar = Jar.open(file)) {
			String text = jar == null ? null : jar.text("version.json");
			return text == null ? -1 : declared(text);
		}
	}

	private static int declared(String versionJson) {
		try {
			JsonObject version = JsonParser.parseString(versionJson).getAsJsonObject();
			return version.has("world_version") ? version.get("world_version").getAsInt() : -1;
		} catch (JsonParseException | IllegalStateException | UnsupportedOperationException | NumberFormatException e) {
			return -1;
		}
	}

	/** Vrai si ce monde vient d'une version de Minecraft que ce serveur ne connaît pas : il l'abîmerait. */
	public static boolean isTooNew(Path save, SavedServer server) {
		try {
			return isTooNew(level(save).data, server);
		} catch (IOException e) {
			return false;
		}
	}

	private static boolean isTooNew(Map<String, Object> data, SavedServer server) {
		long world = Nbt.number(data, "DataVersion", -1);
		int known = dataVersion(server);
		if (world > 0 && known > 0) return world > known;
		return isOlder(server.gameVersion(), Nbt.text(Nbt.map(data, "Version"), "Name"));
	}

	/** Compare 1.21.11 et 26.1. Faux si l'une des deux est inconnue, ou n'est pas une version ordinaire. */
	private static boolean isOlder(String version, String other) {
		String ordinary = "\\d{1,4}(?:\\.\\d{1,4}){1,3}";
		if (version == null || other == null || !version.matches(ordinary) || !other.matches(ordinary)) return false;
		return Arrays.compare(numbers(version), numbers(other)) < 0;
	}

	private static int[] numbers(String version) {
		return Arrays.stream(version.split("\\.")).mapToInt(Integer::parseInt).toArray();
	}

	/** Les mondes que des plugins ont ajoutés à ce serveur. Le solo n'a pas de place pour eux : {@link #toSolo} les laisse de côté. */
	public static List<String> otherWorlds(SavedServer server) throws ServerException {
		try {
			Home home = home(server);
			List<String> others = new ArrayList<>(neighbours(home).stream().map(Worlds::name).toList());
			if (server.kind() == ServerKind.PLUGINS) {
				for (String path : pluginDimensions(home.world())) others.add(path.substring(DIMENSIONS.length()));
			}
			others.sort(null);
			return others;
		} catch (IOException e) {
			throw known(e);
		}
	}

	/**
	 * Les dimensions que ce serveur a en double, comme {@code world/DIM-1} à côté de {@code world_nether/DIM-1} : cela arrive quand Paper
	 * n'a pas réussi à déplacer le Nether d'un monde solo, et en a créé un neuf. Renvoie les dossiers qu'il n'utilise pas. À montrer au
	 * joueur avant {@link #toSolo} : ses constructions sont peut-être dedans.
	 */
	public static List<String> doubled(SavedServer server) throws ServerException {
		try {
			Home home = home(server);
			List<String> unused = new ArrayList<>();
			for (Dimension dimension : dimensions(dataOf(home.world()))) {
				if (!hasTerrain(home.inside(dimension)) || !hasTerrain(home.outside(dimension))) continue;
				Path other = server.kind() == ServerKind.PLUGINS ? home.inside(dimension) : home.outside(dimension);
				unused.add(home.container.relativize(other).toString().replace('\\', '/'));
			}
			return unused;
		} catch (IOException e) {
			throw known(e);
		}
	}

	private static ServerException known(IOException e) {
		return e instanceof ServerException known ? known : new ServerException(Reason.FILES, e.toString(), e);
	}

	// ---- Solo vers serveur ----

	/** Les amis venus en solo. Un serveur vérifie les comptes à sa façon : il ne lit pas ce fichier, qui n'est donc pas copié. */
	private static List<Accounts.Played> friends(Path save) {
		try {
			return Accounts.of(JsonParser.parseString(Files.readString(save.resolve(Accounts.FILE))).getAsJsonObject()).all();
		} catch (IOException | RuntimeException e) {
			// Absent, ou abîmé : leurs affaires restent dans la copie, sous l'identifiant du solo.
			return List.of();
		}
	}

	/** Comme {@link #toServer(Path, SavedServer, Host, Progress)}, sans connaître l'hôte. */
	public static void toServer(Path save, SavedServer server, Progress progress) throws ServerException {
		toServer(save, server, null, progress);
	}

	/**
	 * Copie une sauvegarde solo comme monde d'un serveur qui n'en a pas encore, et reporte dans server.properties ce que le serveur
	 * imposerait sinon au monde. Les autres réglages ne sont pas touchés.
	 *
	 * @param host retrouvera sur le serveur ce que le solo lui montrait. {@code null} s'il est inconnu
	 */
	public static void toServer(Path save, SavedServer server, Host host, Progress progress) throws ServerException {
		progress.at(Step.COPYING, name(save));
		Path directory = server.directory();
		Cargo cargo = new Cargo();
		Path book = null;
		List<Path> made = new ArrayList<>();
		boolean complete = false;
		try (WorldLocks locks = new WorldLocks()) {
			Home home = home(server);
			// Dans ce cas, Paper chercherait le Nether et l'End au mauvais endroit et en créerait de nouveaux.
			if (!home.container.equals(directory.toAbsolutePath().normalize())) throw files("ce serveur range ses mondes ailleurs (world-container)");
			if (!isEmpty(home.world())) throw files("ce serveur a déjà un monde");
			locks.take(save);
			Level level = level(save);
			Map<String, Object> data = level.data;
			List<Path> places = emptyPlaces(home, data, server);
			if (isTooNew(data, server)) throw new ServerException(Reason.WORLD_TOO_NEW, "monde plus récent que " + server.gameVersion());
			ServerProperties properties = ServerProperties.load(directory);
			carryRules(save, data, server, properties);

			List<Dimension> apart = separated(save, data, server);
			UnaryOperator<String> place = withoutPaper(save, false);
			cargo.add(save, "", path -> LEVELS.contains(path) || path.equals(BOOK) || path.equals(Accounts.FILE) ? null : staged(place.apply(path), apart), progress);
			for (int i = 0; i < apart.size(); i++) {
				if (Files.isDirectory(save.resolve("data"))) cargo.add(save.resolve("data"), stage(i) + "/data", path -> path, progress);
			}
			Path parent = home.world().getParent();
			try (WorkFolder work = WorkFolder.create(parent, left -> false)) {
				try {
					cargo.requireRoom(parent);
					cargo.copy(work.path(), progress);
					// La survie est lue : le joueur peut déjà la rouvrir.
					locks.close();
					Path world = work.path().resolve(MAIN);
					boolean recent = isRecent(data);
					WorldPlayers players = new WorldPlayers(world, recent);
					UUID marked = WorldPlayers.marked(data);
					// Un serveur à plugins a pu tenir ce monde en dernier : il ne met jamais à jour l'hôte de level.dat.
					players.settle(data, data.containsKey("Bukkit.Version") ? null : level.written);
					boolean online = !"false".equalsIgnoreCase(properties.get("online-mode"));
					if (host != null) players.toServer(host, marked, online);
					for (Accounts.Played friend : friends(save)) players.toServer(friend, online);
					writeLevel(level, world);
					for (int i = 0; i < apart.size(); i++) writeLevel(level, work.path().resolve(stage(i)));

					Cargo.flush(work.path(), progress);
					progress.check();
					if (Files.isRegularFile(save.resolve(BOOK)) && !Files.exists(directory.resolve(BOOK))) {
						book = Files.copy(save.resolve(BOOK), directory.resolve(BOOK));
					}
					for (Path empty : places) Files.deleteIfExists(empty);
					// Le monde lui-même en dernier : tant qu'il manque, ce serveur n'a pas de monde.
					for (int i = 0; i < apart.size(); i++) {
						Path outside = home.of(apart.get(i));
						Files.createDirectories(outside.getParent());
						Cargo.place(work.path().resolve(stage(i)), outside, progress);
						made.add(outside);
					}
					Cargo.place(world, home.world(), progress);
					made.add(home.world());
				} catch (IOException e) {
					// Effacer une grosse copie partielle est long : le jeu ne doit pas trouver la survie verrouillée pendant ce temps.
					locks.close();
					throw cargo.explain(e, parent, progress);
				}
			}
			if (properties.changed()) properties.save();
			complete = true;
		} catch (IOException e) {
			throw cargo.explain(e, directory, progress);
		} finally {
			if (!complete) {
				for (Path folder : made) Setup.discard(folder.getParent(), folder);
				if (book != null) remove(book);
			}
		}
	}

	/**
	 * Jusqu'à la 1.21.11, un serveur à plugins sort lui-même le Nether et l'End du monde à son premier lancement. S'il n'y arrive pas,
	 * parce qu'un antivirus lit encore ces fichiers, il en crée de tout neufs et n'y revient jamais. Autant les ranger tout de suite comme
	 * lui. Un serveur plus récent veut au contraire un monde entier, qu'il convertit.
	 */
	private static List<Dimension> separated(Path save, Map<String, Object> data, SavedServer server) throws IOException {
		if (server.kind() != ServerKind.PLUGINS || !isBefore(server, NEW_LAYOUT, NEW_LAYOUT_GAME)) return List.of();
		List<Dimension> found = new ArrayList<>();
		for (Dimension dimension : dimensions(data)) if (!isEmpty(save.resolve(dimension.path))) found.add(dimension);
		return found;
	}

	private static boolean isBefore(SavedServer server, int dataVersion, String game) {
		int known = dataVersion(server);
		return known > 0 ? known < dataVersion : isOlder(server.gameVersion(), game);
	}

	/** La place d'un fichier du monde dans le dossier d'attente, qui contient un dossier pour le monde et un par dimension à part. */
	private static String staged(String path, List<Dimension> apart) {
		if (path == null) return null;
		for (int i = 0; i < apart.size(); i++) {
			String dimension = apart.get(i).path;
			if (path.equals(dimension) || path.startsWith(dimension + "/")) return stage(i) + "/" + path;
		}
		return MAIN + "/" + path;
	}

	private static String stage(int index) {
		return "dimension-" + index;
	}

	/**
	 * Les dossiers que le monde va occuper, tous absents ou vides. Paper ne déplace le Nether et l'End hors du monde que si leur dossier
	 * n'existe pas : il montrerait sinon celui qu'il y trouve, ou un tout neuf.
	 */
	private static List<Path> emptyPlaces(Home home, Map<String, Object> data, SavedServer server) throws IOException {
		List<Path> places = new ArrayList<>(List.of(home.world()));
		if (server.kind() == ServerKind.PLUGINS) for (Dimension dimension : dimensions(data)) places.add(home.of(dimension));
		for (Path place : places) if (!isEmpty(place)) throw files("ce serveur a déjà un monde : " + name(place));
		return places;
	}

	/** Un dossier absent compte comme vide. Un lien, jamais : on ne sait pas ce qu'il y a derrière. */
	private static boolean isEmpty(Path folder) throws IOException {
		if (!Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) return true;
		return Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS) && Cargo.children(folder).isEmpty();
	}

	/**
	 * Le serveur impose à chaque démarrage la difficulté et le mode de jeu de server.properties, et l'extrême en 1.21 et 1.21.1. Paper
	 * se sert aussi de la graine et des structures de ce fichier quand il crée une dimension qui manque.
	 */
	private static void carryRules(Path save, Map<String, Object> data, SavedServer server, ServerProperties properties) {
		// Un groupe à part depuis 26.1.
		Map<String, Object> group = Nbt.map(data, "difficulty_settings");
		Map<String, Object> rules = group != null ? group : data;
		String difficulty = group != null ? Nbt.text(group, "difficulty") : pick(DIFFICULTIES, Nbt.number(data, "Difficulty", -1));
		if (difficulty != null && DIFFICULTIES.contains(difficulty)) properties.set("difficulty", difficulty);
		String mode = pick(MODES, Nbt.number(data, "GameType", -1));
		if (mode != null) properties.set("gamemode", mode);
		if (rules.containsKey("hardcore")) properties.set("hardcore", Boolean.toString(Nbt.number(rules, "hardcore", 0) != 0));

		Map<String, Object> generator = generator(save, data);
		if (generator != null && generator.get("seed") instanceof Long seed) properties.set("level-seed", seed.toString());
		for (String key : List.of("generate_features", "generate_structures")) {
			if (generator != null && generator.containsKey(key)) properties.set("generate-structures", Boolean.toString(Nbt.number(generator, key, 1) != 0));
		}
		// Toujours actifs en solo, coupés par défaut sur un serveur. Depuis la 1.21.9, c'est une règle du monde, copiée avec lui.
		boolean old = isBefore(server, RULES_IN_WORLD, "1.21.9");
		if (old) properties.set("enable-command-block", "true");
		carryChoices(save.resolve(CHOICES), old, properties);
	}

	/**
	 * Ce que l'hôte a choisi en solo avec Portcraft, et que Minecraft n'enregistre pas dans le monde. Voir {@code WorldOptions} du mod.
	 *
	 * @param pvp faux depuis la 1.21.9 : c'est alors une règle du monde, copiée avec lui
	 */
	private static void carryChoices(Path file, boolean pvp, ServerProperties properties) {
		try {
			JsonObject choices = JsonParser.parseString(config(file)).getAsJsonObject();
			Map<String, String> wanted = new LinkedHashMap<>();
			// Ce fichier a pu être modifié à la main.
			wanted.put("max-players", Integer.toString(Math.clamp(choices.get("players").getAsInt(), 2, 64)));
			wanted.put("spawn-protection", Integer.toString(Math.clamp(choices.get("spawnProtection").getAsInt(), 0, 1000)));
			wanted.put("player-idle-timeout", Integer.toString(Math.clamp(choices.get("idleMinutes").getAsInt(), 0, 1440)));
			if (pvp) wanted.put("pvp", Boolean.toString(choices.get("pvp").getAsBoolean()));
			wanted.forEach(properties::set);
		} catch (RuntimeException e) {
			// Absent, abîmé ou incomplet : l'hôte n'avait rien choisi, ou on ne sait plus quoi.
		}
	}

	private static String pick(List<String> names, long index) {
		return index >= 0 && index < names.size() ? names.get((int) index) : null;
	}

	/** La graine et les dimensions d'un monde. {@code null} si elles ne se lisent pas. */
	private static Map<String, Object> generator(Path world, Map<String, Object> data) {
		Map<String, Object> old = Nbt.map(data, "WorldGenSettings");
		if (old != null) return old;
		for (String folder : List.of(COMMON, OVERWORLD)) {
			Nbt file = readable(world.resolve(folder + SEED));
			if (file != null) return Nbt.map(file.root(), "data");
		}
		return null;
	}

	// ---- Serveur vers solo ----

	/** Comme {@link #toSolo(SavedServer, Solo, Progress)}, sans rien savoir de l'hôte ni du jeu. */
	public static Path toSolo(SavedServer server, Path saves, String name, Progress progress) throws ServerException {
		return toSolo(server, new Solo(saves, List.of(name, name + " (serveur)"), null, -1, false), progress);
	}

	/**
	 * Copie le monde d'un serveur arrêté vers une nouvelle sauvegarde solo. Renvoie son dossier. Les mondes de {@link #otherWorlds}
	 * restent sur le serveur.
	 */
	public static Path toSolo(SavedServer server, Solo solo, Progress progress) throws ServerException {
		progress.at(Step.COPYING, solo.names.getFirst());
		Path saves = solo.saves;
		Path waiting = saves.resolve(WAITING);
		Cargo cargo = new Cargo();
		try (WorldLocks locks = new WorldLocks()) {
			Home home = home(server);
			Path world = home.world();
			if (isEmpty(world)) throw files("ce serveur n'a pas encore de monde");
			for (Path folder : folders(home)) locks.take(folder);
			Level level = level(world);
			Map<String, Object> data = level.data;
			long version = Nbt.number(data, "DataVersion", -1);
			if (solo.dataVersion > 0 && version > solo.dataVersion) throw new ServerException(Reason.GAME_TOO_OLD, "monde en version de données " + version);
			boolean recent = isRecent(data);

			Path book = server.directory().resolve(BOOK);
			boolean withBook = Files.isRegularFile(book);
			Map<String, Path> apart = recent ? Map.of() : apart(home, data, server, solo.unused);
			UnaryOperator<String> place = recent ? withoutPaper(world, server.kind().plugins()) : path -> path;
			Set<String> aside = new HashSet<>(apart.keySet());
			aside.addAll(LEVELS);
			if (withBook) aside.add(BOOK);
			if (recent && server.kind() == ServerKind.PLUGINS) aside.addAll(pluginDimensions(world));
			cargo.add(world, "", path -> aside.contains(path) ? null : place.apply(path), progress);
			for (Map.Entry<String, Path> dimension : apart.entrySet()) cargo.add(dimension.getValue(), dimension.getKey(), path -> path, progress);
			if (withBook) cargo.add(book, BOOK);
			if (recent && !cargo.has(COMMON + SEED)) throw files("la graine du monde est introuvable");

			Map<String, Object> fight = recent ? null : dragonFight(home, apart);
			Path save;
			try (WorkFolder work = WorkFolder.create(waiting, left -> false)) {
				try {
					Path copy = work.path();
					cargo.requireRoom(copy);
					cargo.copy(copy, progress);
					// Le monde du serveur est lu : il peut déjà redémarrer.
					locks.close();
					WorldPlayers players = new WorldPlayers(copy, recent);
					players.settle(data, null);
					// Un monde reçu d'un ami donnerait sinon à l'hôte l'inventaire de cet ami. Sans cette marque, le jeu relit celui de l'hôte.
					data.remove("singleplayer_uuid");
					if (solo.host != null) players.toSolo(solo.host);
					players.bringBack(data, dimensionsOf(copy, data), progress);
					if (fight != null) data.put("DragonFight", fight);
					String title = title(solo);
					data.put("LevelName", title);
					writeLevel(level, copy);
					Cargo.flush(copy, progress);
					save = free(saves, folderName(title), "");
					work.place(save, progress);
				} catch (IOException e) {
					locks.close();
					throw cargo.explain(e, waiting, progress);
				}
			}
			return save;
		} catch (IOException e) {
			throw cargo.explain(e, saves, progress);
		} finally {
			// Vide, sauf si un autre jeu y travaille aussi ou si un fichier y est resté coincé : le prochain passage le retirera.
			remove(waiting);
		}
	}

	/** À appeler au lancement du jeu : retire les copies qu'une fermeture a interrompues. Rend la main aussitôt. */
	public static void cleanUp(Path saves) {
		Path waiting = saves.resolve(WAITING);
		Thread.ofPlatform().daemon().name("portcraft-menage-mondes").start(() -> {
			WorkFolder.cleanUp(waiting, left -> false);
			remove(waiting);
		});
	}

	/** Un nom qu'aucun monde solo ne montre déjà : deux mondes du même nom ne se distinguent pas dans la liste du jeu. */
	private static String title(Solo solo) throws IOException {
		Set<String> taken = new HashSet<>();
		for (Path save : Cargo.children(solo.saves)) {
			String shown = Nbt.text(dataOf(save), "LevelName");
			if (shown != null) taken.add(shown);
		}
		String title = "";
		for (String name : solo.names) {
			String clean = name.replaceAll("[\\p{C}§]", "").strip();
			if (!clean.isEmpty()) title = clean;
			if (!clean.isEmpty() && !taken.contains(clean)) return clean;
		}
		if (title.isEmpty()) title = "Monde";
		for (int i = 2; ; i++) if (!taken.contains(title + " " + i)) return title + " " + i;
	}

	private static boolean isRecent(Map<String, Object> data) {
		return Nbt.number(data, "DataVersion", 0) >= NEW_LAYOUT;
	}

	/** Les dimensions rangées hors du monde, avec la place que chacune doit reprendre. */
	private static Map<String, Path> apart(Home home, Map<String, Object> data, SavedServer server, boolean unused) throws IOException {
		Map<String, Path> apart = new LinkedHashMap<>();
		for (Dimension dimension : dimensions(data)) {
			Path inside = home.inside(dimension);
			Path outside = home.outside(dimension);
			if (isEmpty(outside)) continue;
			boolean both = hasTerrain(inside) && hasTerrain(outside);
			// Quand il y en a deux, seuls Paper et ses proches lisent celui du dehors.
			boolean chosen = both ? server.kind() == ServerKind.PLUGINS != unused : hasTerrain(outside) || isEmpty(inside);
			if (chosen) apart.put(dimension.path, outside);
		}
		return apart;
	}

	/** Vrai si un joueur est déjà allé dans cette dimension. */
	private static boolean hasTerrain(Path dimension) throws IOException {
		for (Path file : Cargo.children(dimension.resolve("region"))) if (Files.size(file) > 0) return true;
		return false;
	}

	/** Dit si une dimension est dans cette copie. Celles des mods s'y reconnaissent à leur dossier. */
	private static Predicate<String> dimensionsOf(Path copy, Map<String, Object> data) {
		Map<String, Object> known = Nbt.map(generator(copy, data), "dimensions");
		return id -> {
			Matcher parts = DIMENSION.matcher(id);
			if (!parts.matches() || id.contains("..")) return false;
			return VANILLA.contains(id) || known != null && known.containsKey(id)
					|| Files.isDirectory(copy.resolve("dimensions").resolve(parts.group(1)).resolve(parts.group(2)));
		};
	}

	/** Le Nether, l'End, et les dimensions ajoutées par un pack de données. */
	private static List<Dimension> dimensions(Map<String, Object> data) {
		List<Dimension> all = new ArrayList<>(List.of(Dimension.NETHER, Dimension.END));
		Map<String, Object> known = Nbt.map(Nbt.map(data, "WorldGenSettings"), "dimensions");
		if (known == null) return all;
		for (String id : known.keySet()) {
			Matcher parts = DIMENSION.matcher(id);
			if (!parts.matches() || id.contains("..") || VANILLA.contains(id)) continue;
			all.add(new Dimension(parts.group(1) + "_" + parts.group(2), "dimensions/" + parts.group(1) + "/" + parts.group(2)));
		}
		return all;
	}

	/** Paper enregistre le combat contre le dragon dans l'End ; sans lui, un dragon vaincu sur le serveur reviendrait. */
	private static Map<String, Object> dragonFight(Home home, Map<String, Path> apart) {
		Path end = apart.containsKey(Dimension.END.path) ? home.of(Dimension.END) : home.inside(Dimension.END);
		return Nbt.map(dataOf(end), "DragonFight");
	}

	/**
	 * Depuis 26.1, remet à la place habituelle ce que Paper range dans chaque dimension. Un monde qui n'est jamais passé par Paper garde
	 * tous ses fichiers où ils sont. Ce que Paper sait de ses mondes et de ses plugins reste : le solo l'ignore, et il resservira au retour.
	 *
	 * @param used vrai si Paper a tenu ce monde en dernier : ses fichiers sont alors les plus récents
	 */
	private static UnaryOperator<String> withoutPaper(Path world, boolean used) {
		if (!Files.isDirectory(world.resolve(DIMENSIONS + "overworld/data/paper"))) return path -> path;
		Set<String> moved = new HashSet<>();
		for (String file : SHARED) {
			if (Files.isRegularFile(world.resolve(OVERWORLD + file)) && (used || !Files.isRegularFile(world.resolve(COMMON + file)))) moved.add(file);
		}
		return path -> {
			String file = path.substring(path.lastIndexOf('/') + 1);
			if (moved.contains(file)) {
				if (path.equals(OVERWORLD + file)) return COMMON + file;
				if (path.equals(COMMON + file)) return null;
			}
			return PAPER_ONLY.matcher(path).matches() ? null : path;
		};
	}

	/** Depuis 26.1, Paper range les mondes des plugins parmi les dimensions du jeu. Renvoie leur chemin dans le monde. */
	private static List<String> pluginDimensions(Path world) throws IOException {
		List<String> found = new ArrayList<>();
		if (!Files.isDirectory(world.resolve(DIMENSIONS))) return found;
		Map<String, Object> known = Nbt.map(generator(world, dataOf(world)), "dimensions");
		for (Path folder : Cargo.children(world.resolve(DIMENSIONS))) {
			String id = "minecraft:" + name(folder);
			boolean ours = VANILLA.contains(id)
					|| known != null && known.keySet().stream().anyMatch(one -> one.equals(id) || one.startsWith(id + "/"));
			if (!ours && Files.isDirectory(folder)) found.add(DIMENSIONS + name(folder));
		}
		return found;
	}

	// ---- Copie de secours ----

	/**
	 * Copie de secours du monde d'un serveur arrêté, dans son sous-dossier « sauvegardes ». Garde les {@link #KEPT} plus récentes. Renvoie
	 * le fichier. Ce qu'il contient : {@link #backedUp}.
	 */
	public static Path backUp(SavedServer server, Progress progress) throws ServerException {
		Path folder = server.directory().resolve(BACKUPS);
		Cargo cargo = new Cargo();
		Path partial = null;
		try (WorldLocks locks = new WorldLocks()) {
			Home home = home(server);
			progress.at(Step.COPYING, home.level);
			if (isEmpty(home.world())) throw files("ce serveur n'a pas encore de monde");
			for (Path world : everything(home)) {
				locks.take(world);
				cargo.add(world, home.container.relativize(world).toString().replace('\\', '/'), path -> path, progress);
			}
			Files.createDirectories(folder);
			String world = folderName(home.level);
			Pattern ours = Pattern.compile(Pattern.quote(world) + "-\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d-\\d\\d(?: \\(\\d+\\))?\\.zip");
			// Une coupure de courant a pu laisser une archive inachevée.
			for (Path file : files(folder, Pattern.compile(ours + "\\.part"))) remove(file);
			cargo.requireRoom(folder);

			Path archive = free(folder, world + "-" + LocalDateTime.now().format(DATE), ".zip");
			partial = archive.resolveSibling(name(archive) + ".part");
			cargo.zip(partial, progress);
			progress.check();
			Cargo.place(partial, archive, progress);
			partial = null;

			List<Path> older = files(folder, ours);
			older.remove(archive);
			older.sort(Comparator.comparing(file -> name(file).replace(".zip", "")));
			for (int i = 0; i <= older.size() - KEPT; i++) remove(older.get(i));
			return archive;
		} catch (IOException e) {
			throw cargo.explain(e, folder, progress);
		} finally {
			if (partial != null) remove(partial);
		}
	}

	/** Les mondes que met {@link #backUp} dans son archive, ceux des plugins compris. */
	public static List<String> backedUp(SavedServer server) throws ServerException {
		try {
			Home home = home(server);
			return everything(home).stream().map(folder -> home.container.relativize(folder).toString().replace('\\', '/')).toList();
		} catch (IOException e) {
			throw known(e);
		}
	}

	private static List<Path> everything(Home home) throws IOException {
		List<Path> all = folders(home);
		all.addAll(neighbours(home));
		return all;
	}

	private static List<Path> files(Path folder, Pattern names) throws IOException {
		List<Path> found = new ArrayList<>();
		for (Path file : Cargo.children(folder)) {
			if (names.matcher(name(file)).matches() && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) found.add(file);
		}
		return found;
	}

	/** Un fichier de trop n'est pas une raison d'échouer : il sera retiré la prochaine fois. */
	private static void remove(Path file) {
		try {
			Files.deleteIfExists(file);
		} catch (IOException e) {
			// Sans doute ouvert par le joueur.
		}
	}

	// ---- Dossiers ----

	private static Home home(SavedServer server) throws ServerException {
		Path directory = server.directory().toAbsolutePath().normalize();
		try {
			Path container = server.kind().plugins() ? directory.resolve(container(directory)).normalize() : directory;
			String level = ServerProperties.load(directory).get("level-name");
			if (level == null) level = "world";
			Path world = container.resolve(level).normalize();
			if (world.equals(container) || !world.startsWith(container)) throw files("level-name sort du dossier du serveur");
			return new Home(container, container.relativize(world).toString());
		} catch (InvalidPathException e) {
			throw new ServerException(Reason.FILES, "nom de monde impossible", e);
		} catch (IOException e) {
			throw known(e);
		}
	}

	/** Le réglage de Paper qui range les mondes ailleurs. Il était dans bukkit.yml jusqu'à 26.3. */
	private static String container(Path directory) {
		for (String file : List.of("config/paper-global.yml", "bukkit.yml")) {
			Matcher found = CONTAINER.matcher(config(directory.resolve(file)));
			if (!found.find()) continue;
			for (int i = 1; i <= 3; i++) if (found.group(i) != null && !found.group(i).isBlank()) return found.group(i).strip();
		}
		return ".";
	}

	/** Le texte d'un petit fichier de réglages, vide s'il manque ou ne se lit pas. */
	private static String config(Path file) {
		try {
			return Files.isRegularFile(file) && Files.size(file) <= MAX_CONFIG ? new String(Files.readAllBytes(file), StandardCharsets.UTF_8) : "";
		} catch (IOException e) {
			return "";
		}
	}

	/** Les dossiers qui forment le monde d'un serveur : le monde, et jusqu'à la 1.21.11 un par dimension chez Paper. */
	private static List<Path> folders(Home home) {
		List<Path> all = new ArrayList<>(List.of(home.world()));
		for (Dimension dimension : dimensions(dataOf(home.world()))) {
			if (Files.isDirectory(home.of(dimension))) all.add(home.of(dimension));
		}
		return all;
	}

	/** Les autres mondes posés à côté de celui-ci : ceux des plugins, jusqu'à la 1.21.11. */
	private static List<Path> neighbours(Home home) throws IOException {
		List<Path> known = folders(home);
		List<Path> found = new ArrayList<>();
		for (Path folder : Cargo.children(home.container)) {
			if (!known.contains(folder) && LEVELS.stream().anyMatch(level -> Files.isRegularFile(folder.resolve(level)))) found.add(folder);
		}
		found.sort(null);
		return found;
	}

	/** Un nom de dossier permis partout, qui ressemble à celui que le joueur a tapé. */
	static String folderName(String name) {
		String text = name.replaceAll("[\\p{C}§]", "").replaceAll("[/\\\\:*?\"<>|]", "_").strip();
		if (text.length() > MAX_FOLDER_NAME) text = text.substring(0, text.offsetByCodePoints(0, text.codePointCount(0, MAX_FOLDER_NAME)));
		// Windows retire de lui-même les points et les espaces de la fin : le dossier porterait alors un autre nom que prévu.
		text = text.replaceAll("^\\.+|[. ]+$", "").strip();
		if (text.isEmpty()) return "Monde";
		return RESERVED.matcher(text).matches() ? "_" + text : text;
	}

	private static Path free(Path folder, String name, String extension) {
		for (int i = 1; ; i++) {
			Path path = folder.resolve(name + (i == 1 ? "" : " (" + i + ")") + extension);
			if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return path;
		}
	}

	private static String name(Path path) {
		return path.getFileName().toString();
	}

	private static ServerException files(String detail) {
		return new ServerException(Reason.FILES, detail);
	}

	// ---- level.dat ----

	/** @param written quand ce fichier a été enregistré */
	private record Level(Nbt file, Map<String, Object> data, FileTime written) {
	}

	private static Level level(Path world) throws ServerException {
		IOException failure = null;
		for (String name : LEVELS) {
			Path file = world.resolve(name);
			if (!Files.isRegularFile(file)) continue;
			try {
				Nbt level = Nbt.read(file);
				if (data(level) != null) return new Level(level, data(level), Files.getLastModifiedTime(file));
			} catch (IOException e) {
				failure = e;
			}
		}
		throw new ServerException(Reason.FILES, name(world) + (failure == null ? " n'est pas un monde" : " a un level.dat illisible"), failure);
	}

	private static Map<String, Object> data(Nbt level) {
		return Nbt.map(level.root(), "Data");
	}

	/** Comme {@link #level}, mais vide si ce monde n'en a pas de lisible. */
	private static Map<String, Object> dataOf(Path world) {
		try {
			return level(world).data;
		} catch (ServerException e) {
			return Map.of();
		}
	}

	/** {@code null} si ce fichier manque ou est abîmé. */
	private static Nbt readable(Path file) {
		try {
			return Files.isRegularFile(file) ? Nbt.read(file) : null;
		} catch (IOException e) {
			return null;
		}
	}

	/** Dans les deux exemplaires : l'ancien garderait tout ce qui vient d'être corrigé. */
	private static void writeLevel(Level level, Path world) throws IOException {
		Files.createDirectories(world);
		for (String name : LEVELS) {
			Path file = Files.write(world.resolve(name), level.file.bytes(), StandardOpenOption.CREATE_NEW);
			Files.setLastModifiedTime(file, level.written);
		}
	}
}
