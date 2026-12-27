package portcraft.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/** Reconnaît le serveur que le joueur montre : un fichier .jar, un script de lancement, ou le dossier qui le contient. */
public final class Inspector {
	/** Au-delà, c'est un dossier de téléchargements, pas un serveur. */
	private static final int MAX_JARS = 64;
	private static final int MAX_ENTRIES = 5_000;
	private static final int MAX_SCRIPTS = 32;
	private static final int MAX_SCRIPT = 64 * 1024;
	private static final int MAX_LINE = 4_096;
	/** Largement de quoi lire le fichier d'arguments de NeoForge, ou le début d'un journal. */
	private static final int MAX_TEXT = 1024 * 1024;

	private static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");
	private static final String ARGS = WINDOWS ? "win_args.txt" : "unix_args.txt";
	private static final String JVM_ARGS = "user_jvm_args.txt";
	private static final List<String> SCRIPTS = List.of(".bat", ".cmd", ".sh", ".command", ".ps1");

	/** Où l'installateur de chaque chargeur range sa version. NeoForge s'appelait encore « forge » en 1.20.1. */
	private static final Map<String, String> LOADERS = ordered("libraries/net/neoforged/neoforge", "NeoForge", "libraries/net/neoforged/forge", "NeoForge",
			"libraries/net/minecraftforge/forge", "Forge");
	/** Début du nom de la classe de lancement de chaque hybride. Youer et Banner avant Mohist : ils partagent son paquet. */
	private static final Map<String, String> HYBRIDS = ordered("io.izzel.arclight.", "Arclight", "com.mohistmc.launcher.youer.", "Youer", "com.mohistmc.youer.",
			"Youer", "com.mohistmc.launcher.silkard.", "Silkard", "com.mohistmc.banner.", "Banner", "com.mohistmc.", "Mohist", "com.taiyitistmc.", "Taiyitist",
			"org.kettingpowered.", "Ketting", "org.magmafoundation.", "Magma", "org.teneted.", "NeoTenet");
	/** Les mods qui font lire des plugins à un serveur Fabric. */
	private static final Map<String, String> HYBRID_MODS = Map.of("cardboard", "Cardboard", "banner", "Banner", "taiyitist", "Taiyitist", "silkard", "Silkard");
	/** Paper en dernier : « aspaper » le contient aussi. */
	private static final Map<String, String> PLUGIN_BRANDS = ordered("purpur", "Purpur", "pufferfish", "Pufferfish", "folia", "Folia", "leaves", "Leaves", "leaf",
			"Leaf", "divinemc", "DivineMC", "aspaper", "ASPaper", "gale", "Gale", "canvas", "Canvas", "craftbukkit", "CraftBukkit", "spigot", "Spigot", "paper",
			"Paper");

	/** Une version du jeu dans un texte plus long : 1.7 à 1.21.x, puis 26.1 et la suite. */
	private static final Pattern GAME = Pattern.compile("(?<![\\d.])(?:1\\.(?:[7-9]|1\\d|2[01])|(?:2[6-9]|[3-9]\\d)\\.\\d{1,2})(?:\\.\\d{1,2})?(?!\\d|\\.\\d)");
	/** Une version du jeu seule, essais compris : 26.4.1, 1.21.1-rc1, 26.1-snapshot-1, 25w14craftmine. */
	private static final Pattern VERSION = Pattern.compile("\\d{1,3}\\.\\d{1,3}(?:\\.\\d{1,3})?(?:-(?:pre|rc|snapshot)-?\\d{1,3})?|\\d\\dw\\d\\d[a-z]{1,20}");
	private static final Pattern LOG_VERSION = Pattern.compile("Starting minecraft server version (" + VERSION + ")");
	private static final Pattern ARGS_VERSION = Pattern.compile("--fml\\.mcVersion\\s+(" + VERSION + ")(?=\\s|$)");
	/** Des morceaux qu'un serveur range lui-même dans ses sous-dossiers : ils ne se lancent pas seuls, ou pas comme le joueur le croit. */
	private static final Pattern PIECE = Pattern.compile(
			"(.+)/(?:versions/([^/]+)/[^/]+-\\2|bundler/.+|cache/(?:mojang|patched)_[^/]+|\\.fabric/server/[^/]+|libraries/net/minecraft/server/.+)\\.jar", Pattern.CASE_INSENSITIVE);
	private static final Set<String> SUBFOLDERS = Set.of("libraries", "versions", "cache", "bundler", "plugins", "mods", "config", "logs", "crash-reports", "world",
			"world_nether", "world_the_end", ".fabric");
	/** Les refus, du moins au plus utile à dire quand un dossier en contient plusieurs. */
	private static final List<ServerException.Reason> REFUSALS = List.of(ServerException.Reason.NOT_A_SERVER, ServerException.Reason.OTHER_JAR,
			ServerException.Reason.FILES, ServerException.Reason.PROXY, ServerException.Reason.INSTALLER);

	private static final Pattern VARIABLE = Pattern.compile("(?:@?set\\s+\"?|export\\s+|\\$)?([A-Za-z_]\\w*)\\s*=\\s*(.*)", Pattern.CASE_INSENSITIVE);
	private static final Pattern REFERENCE = Pattern.compile("%(\\w+)%|!(\\w+)!|\\$\\{(\\w+)}|\\$(\\w+)");
	private static final Pattern WORD = Pattern.compile("\"([^\"]*)\"|'([^']*)'|(\\S+)");

	private Inspector() {
	}

	/** Lit des fichiers : à appeler hors du fil du jeu. Ne modifie ni n'exécute rien. */
	public static Found inspect(Path choice) throws ServerException {
		Path path = choice.toAbsolutePath().normalize();
		if (Files.isDirectory(path)) return folderOrAbove(path);
		String name = name(path);
		if (!Files.isRegularFile(path)) throw new ServerException(ServerException.Reason.FILES, name + " est introuvable");
		if (isScript(name)) return script(path);
		if (!isJar(name)) throw refusal(name + " n'est ni un .jar, ni un script de lancement");
		Path owner = owner(path);
		// Lancer le fichier de Mojang posé à côté de Fabric ouvrirait le monde sans ses mods, et effacerait tout ce qu'ils y ont ajouté.
		if (owner == null && parts(path.getParent()).contains(name.toLowerCase(Locale.ROOT))) owner = path.getParent();
		Found whole = whole(owner);
		return whole != null ? whole : jar(path.getParent(), path);
	}

	/**
	 * Vrai si un serveur est déjà chez lui dans ce dossier. Sinon son .jar y est posé parmi d'autres choses, comme dans Téléchargements :
	 * le lancer là y répandrait tous ses fichiers. À appeler hors du fil du jeu.
	 */
	public static boolean looksInstalled(Path directory) {
		if (Files.isRegularFile(directory.resolve("server.properties")) || Files.isRegularFile(directory.resolve("eula.txt"))) return true;
		// Le dossier du jeu a lui aussi « versions » et « libraries ».
		if (Files.exists(directory.resolve("launcher_profiles.json")) || Files.exists(directory.resolve("options.txt"))
				|| Files.isDirectory(directory.resolve("saves"))) return false;
		// Seulement « world », le nom d'origine : une carte téléchargée a aussi un level.dat.
		return Files.isDirectory(directory.resolve("libraries")) || Files.isDirectory(directory.resolve("versions"))
				|| Files.isRegularFile(directory.resolve("world/level.dat"));
	}

	/** Le dossier du serveur dont ce fichier n'est qu'un morceau, ou {@code null} s'il n'en a pas l'air. */
	private static Path owner(Path file) {
		Matcher piece = PIECE.matcher(file.toString().replace('\\', '/'));
		return piece.matches() ? Path.of(piece.group(1) + "/") : null;
	}

	/** {@code null} si ce dossier n'est finalement pas celui d'un serveur : le fichier est alors à juger seul. */
	private static Found whole(Path owner) {
		if (owner == null) return null;
		try {
			return folder(owner);
		} catch (ServerException e) {
			return null;
		}
	}

	/** Le joueur montre parfois « world » ou « plugins » : le serveur est alors juste au-dessus. */
	private static Found folderOrAbove(Path directory) throws ServerException {
		try {
			Found found = folder(directory);
			Found whole = whole(owner(directory.resolve(launched(found))));
			return whole != null ? whole : found;
		} catch (ServerException e) {
			Path above = directory.getParent();
			if (above == null || !SUBFOLDERS.contains(name(directory).toLowerCase(Locale.ROOT)) && !Files.exists(directory.resolve("level.dat"))) throw e;
			try {
				return folder(above);
			} catch (ServerException ignored) {
				throw e;
			}
		}
	}

	private static Found folder(Path directory) throws ServerException {
		Map<Launch, Found> servers = new LinkedHashMap<>();
		ServerException refusal = refusal("aucun serveur dans ce dossier");
		for (Path file : files(directory, Inspector::isJar, MAX_JARS)) {
			try {
				Found found = jar(directory, file);
				servers.put(found.launch(), found);
			} catch (ServerException e) {
				if (REFUSALS.indexOf(e.reason()) > REFUSALS.indexOf(refusal.reason())) refusal = e;
			}
		}
		Found loader = loader(directory);
		if (loader != null) servers.put(loader.launch(), loader);
		if (servers.size() > 1) {
			// Arclight installe NeoForge ou Forge pour son compte, avec leur run.bat : le lancer démarrerait un serveur sans plugins.
			if (loader != null && servers.values().stream().anyMatch(found -> found.kind() == ServerKind.HYBRID)) servers.remove(loader.launch());
			if (servers.values().stream().anyMatch(found -> found.kind() != ServerKind.VANILLA)) {
				Set<String> parts = parts(directory);
				servers.values().removeIf(found -> found.kind() == ServerKind.VANILLA && parts.contains(launched(found).toLowerCase(Locale.ROOT)));
			}
		}
		if (servers.isEmpty()) throw refusal;
		if (servers.size() == 1) return servers.values().iterator().next();
		Map<Launch, Found> chosen = new HashMap<>();
		for (Path script : files(directory, Inspector::isScript, MAX_SCRIPTS)) {
			for (Found found : started(directory, script)) {
				if (servers.containsKey(found.launch())) chosen.put(found.launch(), found);
			}
		}
		if (chosen.size() == 1) return chosen.values().iterator().next();
		throw several(servers.values());
	}

	private static Found script(Path file) throws ServerException {
		Path directory = file.getParent();
		Collection<Found> servers = started(directory, file);
		if (servers.size() == 1) {
			Found found = servers.iterator().next();
			// Le run.bat d'un hybride vient du NeoForge qu'il a installé, voir plus haut.
			Found whole = launched(found).startsWith("@") ? whole(directory) : null;
			return whole != null && whole.kind() == ServerKind.HYBRID ? whole : found;
		}
		if (servers.size() > 1) throw several(servers);
		// Un script qui en appelle un autre, ou trop compliqué : ses voisins en disent souvent plus.
		return folder(directory);
	}

	private static ServerException several(Collection<Found> servers) {
		return new ServerException(ServerException.Reason.SEVERAL_SERVERS, String.join(", ", servers.stream().map(Inspector::launched).toList()));
	}

	/** Le fichier lancé. */
	private static String launched(Found found) {
		return found.launch().program().getLast();
	}

	private static ServerException refusal(String detail) {
		return new ServerException(ServerException.Reason.NOT_A_SERVER, detail);
	}

	/**
	 * Reconnaît un .jar à son contenu, jamais à son nom : beaucoup de joueurs renomment le leur en « server.jar ».
	 *
	 * @param directory le dossier du serveur, celui d'où il sera lancé
	 */
	private static Found jar(Path directory, Path file) throws ServerException {
		String name = name(file);
		Launch launch = Launch.jar(directory.relativize(file).toString().replace('\\', '/'));
		try (Jar jar = Jar.open(file)) {
			if (jar == null) throw refusal(name + " n'est pas un vrai fichier .jar");
			String main = jar.manifest("Main-Class");
			String hybrid = hybrid(main);
			if (hybrid != null) return new Found(directory, launch, ServerKind.HYBRID, hybrid, version(jar, directory, name));
			if (main.startsWith("com.velocitypowered.") || main.startsWith("net.md_5.bungee.")) {
				throw new ServerException(ServerException.Reason.PROXY, name);
			}
			if (main.equals("net.fabricmc.installer.ServerLauncher") && jar.has("install.properties")) {
				return modded(directory, launch, "Fabric", id(properties(jar.text("install.properties")).get("game-version")));
			}
			if (jar.has("install_profile.json") || main.startsWith("net.minecraftforge.installer.") || main.startsWith("net.fabricmc.installer.")
					|| main.startsWith("org.quiltmc.installer.")) {
				throw new ServerException(ServerException.Reason.INSTALLER, name);
			}
			// Ces deux-là ne font que lancer ce qu'un installateur a préparé à côté d'eux.
			if (main.startsWith("net.neoforged.serverstarterjar.") || main.startsWith("net.minecraftforge.bootstrap.")) {
				Found loader = loader(directory);
				if (loader == null) throw new ServerException(ServerException.Reason.INSTALLER, name + " attend un serveur déjà installé dans ce dossier");
				return loader;
			}
			// Le fichier de Fabric Loader lui-même porte la même classe de lancement, mais avec une fiche de mod.
			boolean mod = Addons.isMod(jar);
			if (!mod && main.startsWith("net.fabricmc.loader.") && main.endsWith(".FabricServerLauncher")) {
				return modded(directory, launch, "Fabric", behind(directory, "fabric", jar));
			}
			if (!mod && main.startsWith("org.quiltmc.loader.") && main.endsWith(".QuiltServerLauncher")) {
				return modded(directory, launch, "Quilt", behind(directory, "quilt", jar));
			}
			// Forge jusqu'à la 1.16, quand il se lançait encore d'un seul fichier.
			if (main.equals("net.minecraftforge.server.ServerMain") || main.equals("net.minecraftforge.fml.relauncher.ServerLaunchWrapper")) {
				return new Found(directory, launch, ServerKind.MODS, "Forge", version(jar, directory, name));
			}
			if (jar.has("net/minecraft/client/main/Main.class") || main.startsWith("net.minecraft.client.")) {
				throw new ServerException(ServerException.Reason.OTHER_JAR, name + " est le jeu, pas un serveur");
			}
			if (isBukkit(jar, main)) {
				return new Found(directory, launch, ServerKind.PLUGINS, pluginBrand(jar, name), version(jar, directory, name));
			}
			if (main.equals("net.minecraft.bundler.Main") || main.startsWith("net.minecraft.server.") && isWhole(jar)) {
				return new Found(directory, launch, ServerKind.VANILLA, "Vanilla", version(jar, directory, name));
			}
			if (mod || Addons.isPlugin(jar) || jar.has("velocity-plugin.json") || jar.has("bungee.yml")) {
				throw new ServerException(ServerException.Reason.OTHER_JAR, name + " est un mod ou un plugin");
			}
			throw refusal(name + " n'est pas un serveur Minecraft connu");
		}
	}

	/** @param said la version qu'annonce le lanceur, ou {@code null} */
	private static Found modded(Path directory, Launch launch, String brand, String said) throws ServerException {
		String version = said != null ? said : traces(directory);
		for (Addons.Addon mod : Addons.list(directory.resolve("mods"))) {
			String hybrid = mod.enabled() ? HYBRID_MODS.get(mod.id()) : null;
			if (hybrid != null) return new Found(directory, launch, ServerKind.HYBRID, hybrid, version);
		}
		return new Found(directory, launch, ServerKind.MODS, brand, version);
	}

	private static String hybrid(String main) {
		for (Map.Entry<String, String> known : HYBRIDS.entrySet()) {
			if (main.startsWith(known.getKey())) return known.getValue();
		}
		return null;
	}

	/** Paper et ses dérivés, Spigot et CraftBukkit. */
	private static boolean isBukkit(Jar jar, String main) {
		if (main.equals("org.bukkit.craftbukkit.Main")) return isWhole(jar);
		String behind = jar.text("META-INF/main-class");
		return main.startsWith("org.bukkit.craftbukkit.") || jar.has("META-INF/download-context") || jar.has("patch.properties") && main.contains("clip")
				|| behind != null && behind.startsWith("org.bukkit.craftbukkit.");
	}

	/** Depuis la 1.18, le fichier que le serveur extrait dans « versions » n'a plus ses bibliothèques : il ne démarre pas seul. */
	private static boolean isWhole(Jar jar) {
		return jar.has("joptsimple/OptionParser.class") || jar.has("org/bukkit/craftbukkit/libs/joptsimple/OptionParser.class");
	}

	/** La liste des versions contient le nom du projet, comme « 1.21.1/purpur-1.21.1.jar ». Les plus vieux n'ont que leur nom de fichier. */
	private static String pluginBrand(Jar jar, String fileName) {
		String versions = jar.text("META-INF/versions.list");
		for (String text : new String[] {versions, fileName}) {
			if (text == null) continue;
			String lower = text.toLowerCase(Locale.ROOT);
			for (Map.Entry<String, String> known : PLUGIN_BRANDS.entrySet()) {
				if (lower.contains(known.getKey())) return known.getValue();
			}
		}
		return jar.manifest("Main-Class").startsWith("org.bukkit.craftbukkit.") ? "Spigot" : "Paper";
	}

	/** La version que ce fichier annonce, sinon celle que montrent les traces d'un lancement passé, sinon {@code null}. */
	private static String version(Jar jar, Path directory, String fileName) {
		String said = id(jsonText(jar.text("version.json"), "id"));
		if (said != null) return said;
		for (String text : new String[] {jar.text("META-INF/versions.list"), properties(jar.text("patch.properties")).get("version"),
				jar.manifest("Implementation-Version"), fileName}) {
			String version = gameIn(text);
			if (version != null) return version;
		}
		return traces(directory);
	}

	private static String traces(Path directory) {
		Matcher log = LOG_VERSION.matcher(text(directory.resolve("logs/latest.log"), MAX_TEXT));
		if (log.find()) return log.group(1);
		String history = jsonText(text(directory.resolve("version_history.json"), MAX_TEXT), "currentVersion");
		if (history != null) {
			// Comme « 1.21.1-130-abcdef (MC: 1.21.1) ».
			int game = history.indexOf("MC: ");
			String version = gameIn(game < 0 ? history : history.substring(game));
			if (version != null) return version;
		}
		for (String folder : new String[] {"versions", "libraries/net/minecraft/server"}) {
			List<String> versions = subfolders(directory.resolve(folder));
			if (versions.size() == 1) return gameIn(versions.getFirst());
		}
		return null;
	}

	/** Une version écrite seule, ou {@code null} si ce texte n'y ressemble pas. */
	private static String id(String text) {
		if (text == null) return null;
		// Les versions d'avant la 1.16 s'annonçaient comme « 1.14.4 / f0d1d9 ».
		String id = text.strip().split(" ", 2)[0];
		return VERSION.matcher(id).matches() ? id : null;
	}

	private static String gameIn(String text) {
		if (text == null) return null;
		Matcher found = GAME.matcher(text);
		return found.find() ? found.group() : null;
	}

	/** La version du jeu que lance fabric-server-launch.jar, dont le vrai serveur est dans un autre fichier. */
	private static String behind(Path directory, String loader, Jar launcher) {
		Path file = inside(directory, gameJar(directory, loader));
		if (file != null && Files.isRegularFile(file)) {
			try (Jar jar = Jar.open(file)) {
				String version = jar == null ? null : id(jsonText(jar.text("version.json"), "id"));
				if (version != null) return version;
			} catch (ServerException e) {
				// Le lanceur saura le retélécharger ou le dire : ici, seule la version manque.
			}
		}
		Matcher mappings = Pattern.compile("/intermediary/(" + VERSION + ")/").matcher(launcher.manifest("Class-Path"));
		return mappings.find() ? mappings.group(1) : null;
	}

	private static String gameJar(Path directory, String loader) {
		return properties(text(directory.resolve(loader + "-server-launcher.properties"), MAX_SCRIPT)).getOrDefault("serverJar", "server.jar");
	}

	/** Les fichiers de ce dossier que lance un autre fichier : le serveur de Mojang derrière Fabric, Quilt ou un vieux Forge. En minuscules. */
	private static Set<String> parts(Path directory) {
		Set<String> parts = new LinkedHashSet<>();
		for (String loader : List.of("fabric", "quilt")) {
			if (Files.isRegularFile(directory.resolve(loader + "-server-launch.jar")) || Files.isRegularFile(directory.resolve(loader + "-server-launcher.properties"))) {
				parts.add(gameJar(directory, loader).toLowerCase(Locale.ROOT));
			}
		}
		try {
			for (Path file : files(directory, name -> isJar(name) && name.toLowerCase(Locale.ROOT).startsWith("minecraft_server"), MAX_JARS)) {
				parts.add(name(file).toLowerCase(Locale.ROOT));
			}
		} catch (ServerException e) {
			// Un fichier choisi dans un énorme dossier de téléchargements : il n'y a pas de vieux Forge autour.
		}
		return parts;
	}

	/** NeoForge ou Forge, préparé par son installateur. {@code null} s'il n'y en a pas. */
	private static Found loader(Path directory) throws ServerException {
		List<Found> all = new ArrayList<>();
		for (String place : LOADERS.keySet()) {
			List<String> versions = new ArrayList<>(subfolders(directory.resolve(place)));
			versions.sort((a, b) -> Arrays.compare(numbers(b), numbers(a)));
			for (String version : versions) {
				Found found = loader(directory, place, version);
				if (found != null) all.add(found);
			}
		}
		if (all.size() > 1) {
			// Une mise à jour laisse l'ancienne version à côté : le script dit laquelle sert. Sans lui, la plus récente.
			for (Path script : files(directory, Inspector::isScript, MAX_SCRIPTS)) {
				for (String target : targets(text(script, MAX_SCRIPT))) {
					for (Found found : all) {
						if (found.launch().program().getFirst().equals("@" + withArgs(target))) return found;
					}
				}
			}
		}
		return all.isEmpty() ? null : all.getFirst();
	}

	private static Found loader(Path directory, String place, String version) {
		String arguments = place + "/" + version + "/" + ARGS;
		Path file = directory.resolve(arguments);
		if (!Files.isRegularFile(file)) return null;
		List<String> jvm = Files.isRegularFile(directory.resolve(JVM_ARGS)) ? List.of("@" + JVM_ARGS) : List.of();
		Matcher said = ARGS_VERSION.matcher(text(file, MAX_TEXT));
		String game = said.find() ? said.group(1) : place.endsWith("/neoforge") ? neoForgeGame(version) : gameIn(version);
		return new Found(directory, new Launch(jvm, List.of("@" + arguments)), ServerKind.MODS, LOADERS.get(place), game != null ? game : traces(directory));
	}

	/** 21.1.255 est pour Minecraft 1.21.1, et 21.0.10 pour 1.21. Depuis 26.1, la version du jeu est reprise en entier : 26.4.1.5 est pour 26.4.1. */
	static String neoForgeGame(String version) {
		int[] numbers = numbers(version.split("[-+]", 2)[0]);
		if (numbers.length < 3 || numbers[0] == 0) return null;
		if (numbers[0] < 26) return "1." + numbers[0] + (numbers[1] == 0 ? "" : "." + numbers[1]);
		return numbers[0] + "." + numbers[1] + (numbers[2] == 0 ? "" : "." + numbers[2]);
	}

	private static int[] numbers(String version) {
		return Pattern.compile("\\d{1,9}").matcher(version).results().limit(8).mapToInt(number -> Integer.parseInt(number.group())).toArray();
	}

	/** Les serveurs que lance un script. */
	private static Collection<Found> started(Path directory, Path script) throws ServerException {
		Map<Launch, Found> all = new LinkedHashMap<>();
		for (String target : targets(text(script, MAX_SCRIPT))) {
			Path file = inside(directory, withArgs(target));
			if (file == null || !Files.isRegularFile(file)) continue;
			try {
				Found found = target.endsWith("_args.txt") ? loaderAt(directory, file) : jar(directory, file);
				if (found != null) all.put(found.launch(), found);
			} catch (ServerException e) {
				// Un script lance parfois aussi un installateur, ou un outil : seul le serveur compte.
			}
		}
		return all.values();
	}

	private static Found loaderAt(Path directory, Path arguments) {
		Path version = arguments.getParent();
		String place = directory.relativize(version.getParent()).toString().replace('\\', '/');
		return LOADERS.containsKey(place) ? loader(directory, place, name(version)) : null;
	}

	/** Le même fichier d'arguments, mais pour ce système : un run.sh se montre aussi sous Windows. */
	private static String withArgs(String target) {
		return target.replaceFirst("(?:win|unix)_args\\.txt$", ARGS);
	}

	/** Ce que ce script donne à Java : des noms de .jar ou de fichiers d'arguments, avec des « / ». Rien n'est exécuté. */
	private static Set<String> targets(String script) {
		Set<String> targets = new LinkedHashSet<>();
		Map<String, String> variables = new HashMap<>();
		// Une commande longue continue à la ligne suivante après ^, \ ou `, selon le langage.
		for (String raw : script.replaceAll("[\\^\\\\`]\\r?\\n", " ").split("\\r?\\n")) {
			String line = expand(raw.strip(), variables);
			String lower = line.toLowerCase(Locale.ROOT);
			if (lower.startsWith("#") || lower.startsWith("::") || lower.matches("@?(?:rem|echo)\\b.*")) continue;
			Matcher variable = VARIABLE.matcher(line);
			if (variable.matches()) {
				variables.put(variable.group(1).toLowerCase(Locale.ROOT), variable.group(2).replaceAll("^[\"']|[\"']$", ""));
				continue;
			}
			boolean jar = false;
			for (Matcher word = WORD.matcher(line); word.find();) {
				String text = word.group(1) != null ? word.group(1) : word.group(2) != null ? word.group(2) : word.group(3);
				if (jar) targets.add(relative(text));
				else if (text.startsWith("@") && text.endsWith("_args.txt") && !text.endsWith(JVM_ARGS)) targets.add(relative(text.substring(1)));
				jar = text.equalsIgnoreCase("-jar");
			}
		}
		return targets;
	}

	private static String expand(String line, Map<String, String> variables) {
		StringBuilder text = new StringBuilder();
		Matcher reference = REFERENCE.matcher(line);
		int from = 0;
		while (reference.find() && text.length() < MAX_LINE) {
			String name = reference.group(1) != null ? reference.group(1) : reference.group(2) != null ? reference.group(2)
					: reference.group(3) != null ? reference.group(3) : reference.group(4);
			String value = variables.get(name.toLowerCase(Locale.ROOT));
			text.append(line, from, reference.start()).append(value != null ? value : reference.group());
			from = reference.end();
		}
		text.append(line, from, line.length());
		// Une variable qui se contient elle-même doublerait à chaque ligne.
		return text.length() > MAX_LINE ? text.substring(0, MAX_LINE) : text.toString();
	}

	/** « %~dp0 » et ses semblables désignent le dossier du script, déjà connu. */
	private static String relative(String target) {
		return target.replaceFirst("(?i)^(?:%~dp0[\\\\/]*|(?:%cd%|\\$PSScriptRoot|\\$PWD|\\$\\(pwd\\)|\\.)[\\\\/]+)", "").replaceFirst("(?i)(\\.jar)[;)&|]+$", "$1")
				.replace('\\', '/');
	}

	/** {@code null} si ce chemin sort du dossier : un script piégé ne doit pas faire ouvrir un fichier ailleurs, ni sur un autre PC. */
	private static Path inside(Path directory, String name) {
		try {
			Path file = directory.resolve(name).normalize();
			return file.startsWith(directory) && !file.equals(directory) ? file : null;
		} catch (InvalidPathException e) {
			return null;
		}
	}

	private static List<Path> files(Path directory, Predicate<String> wanted, int max) throws ServerException {
		List<Path> all = new ArrayList<>();
		int seen = 0;
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
			for (Path entry : entries) {
				if (wanted.test(name(entry)) && Files.isRegularFile(entry)) all.add(entry);
				if (all.size() > max || ++seen > MAX_ENTRIES) throw refusal("trop de fichiers dans ce dossier pour que ce soit celui d'un serveur");
			}
		} catch (IOException | DirectoryIteratorException e) {
			if (e instanceof ServerException known) throw known;
			throw new ServerException(ServerException.Reason.FILES, name(directory) + " ne s'ouvre pas", e);
		}
		all.sort(null);
		return all;
	}

	private static List<String> subfolders(Path directory) {
		List<String> all = new ArrayList<>();
		if (!Files.isDirectory(directory)) return all;
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory, Files::isDirectory)) {
			for (Path entry : entries) {
				all.add(name(entry));
				if (all.size() == MAX_JARS) break;
			}
		} catch (IOException | DirectoryIteratorException e) {
			return List.of();
		}
		return all;
	}

	/** Le début d'un fichier texte, ou un texte vide s'il manque. */
	private static String text(Path file, int max) {
		if (!Files.isRegularFile(file)) return "";
		try (InputStream in = Files.newInputStream(file)) {
			return new String(in.readNBytes(max), StandardCharsets.UTF_8);
		} catch (IOException e) {
			return "";
		}
	}

	private static Map<String, String> properties(String text) {
		Map<String, String> values = new HashMap<>();
		if (text == null) return values;
		try {
			Properties read = new Properties();
			read.load(new StringReader(text));
			read.stringPropertyNames().forEach(key -> values.put(key, read.getProperty(key).strip()));
		} catch (IOException | IllegalArgumentException e) {
			// Fichier mal écrit : comme s'il était vide.
		}
		return values;
	}

	private static String jsonText(String json, String key) {
		if (json == null) return null;
		try {
			JsonElement value = JsonParser.parseString(json) instanceof JsonObject object ? object.get(key) : null;
			return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
		} catch (JsonParseException e) {
			return null;
		}
	}

	private static boolean isJar(String name) {
		return name.toLowerCase(Locale.ROOT).endsWith(".jar");
	}

	private static boolean isScript(String name) {
		String lower = name.toLowerCase(Locale.ROOT);
		return SCRIPTS.stream().anyMatch(lower::endsWith);
	}

	private static String name(Path path) {
		return path.getFileName() == null ? path.toString() : path.getFileName().toString();
	}

	private static Map<String, String> ordered(String... pairs) {
		Map<String, String> map = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) map.put(pairs[i], pairs[i + 1]);
		return map;
	}
}
