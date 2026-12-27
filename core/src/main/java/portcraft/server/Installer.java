package portcraft.server;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import portcraft.server.ServerException.Reason;

/** Installe un serveur neuf, toujours depuis la source officielle de son éditeur. Tout est bloquant : hors du fil du jeu. */
public final class Installer {
	/**
	 * Les serveurs que Portcraft sait installer. Aucun ne réunit mods et plugins : ceux qui existent contiennent des fichiers de Mojang
	 * ou les prennent ailleurs que chez lui. Le joueur peut en ajouter un lui-même.
	 */
	public enum Flavor {
		PAPER(ServerKind.PLUGINS, "Paper", "PaperMC", "GPL-3.0", "https://papermc.io/software/paper"),
		VANILLA(ServerKind.VANILLA, "Vanilla", "Mojang", "Minecraft EULA", "https://www.minecraft.net/download/server"),
		FABRIC(ServerKind.MODS, "Fabric", "FabricMC", "Apache-2.0", "https://fabricmc.net/use/server/"),
		NEOFORGE(ServerKind.MODS, "NeoForge", "NeoForged", "LGPL-2.1", "https://neoforged.net/");

		private final ServerKind kind;
		private final String brand;
		private final String publisher;
		private final String license;
		private final String page;

		Flavor(ServerKind kind, String brand, String publisher, String license, String page) {
			this.kind = kind;
			this.brand = brand;
			this.publisher = publisher;
			this.license = license;
			this.page = page;
		}

		/** Qui le fait : ni Portcraft ni, sauf pour {@link #VANILLA}, Mojang. */
		public String publisher() {
			return publisher;
		}

		public String license() {
			return license;
		}

		/** Sa page officielle, à ouvrir dans un navigateur. */
		public String page() {
			return page;
		}
	}

	/**
	 * Un serveur proposé pour une version du jeu.
	 *
	 * @param stable faux si son éditeur le dit encore en essai pour cette version
	 */
	public record Choice(Flavor flavor, ServerKind kind, String brand, boolean stable) {
	}

	private enum State {
		STABLE, TRIAL, NONE
	}

	private record Release(State paper, State neoForge) {
	}

	/** Relevé le 24/12/2026 chez PaperMC et NeoForged. Fabric et Mojang ont une version stable partout. */
	private static final Map<String, Release> RELEASES = Map.ofEntries(
			Map.entry("1.21", new Release(State.STABLE, State.STABLE)),
			Map.entry("1.21.1", new Release(State.STABLE, State.STABLE)),
			Map.entry("1.21.2", new Release(State.NONE, State.TRIAL)),
			Map.entry("1.21.3", new Release(State.STABLE, State.STABLE)),
			Map.entry("1.21.4", new Release(State.STABLE, State.STABLE)),
			Map.entry("1.21.5", new Release(State.TRIAL, State.STABLE)),
			Map.entry("1.21.6", new Release(State.STABLE, State.TRIAL)),
			Map.entry("1.21.7", new Release(State.STABLE, State.TRIAL)),
			Map.entry("1.21.8", new Release(State.STABLE, State.STABLE)),
			Map.entry("1.21.9", new Release(State.TRIAL, State.TRIAL)),
			Map.entry("1.21.10", new Release(State.STABLE, State.STABLE)),
			Map.entry("1.21.11", new Release(State.STABLE, State.STABLE)),
			Map.entry("26.1", new Release(State.NONE, State.TRIAL)),
			Map.entry("26.1.1", new Release(State.TRIAL, State.TRIAL)),
			Map.entry("26.1.2", new Release(State.STABLE, State.STABLE)),
			Map.entry("26.2", new Release(State.STABLE, State.STABLE)),
			Map.entry("26.3", new Release(State.STABLE, State.STABLE)),
			Map.entry("26.4", new Release(State.TRIAL, State.TRIAL)),
			Map.entry("26.4.1", new Release(State.TRIAL, State.TRIAL)));

	/** Du plus sûr au moins sûr, dans les mots de PaperMC. */
	private static final List<String> PAPER_CHANNELS = List.of("STABLE", "BETA", "ALPHA");
	/** Une version finit dans des adresses, des chemins et des commandes : rien d'autre que ces caractères. */
	private static final Pattern VERSION = Pattern.compile("[0-9][0-9A-Za-z.+-]*");
	/** NeoForge refait une partie du jeu sur place : quelques minutes, plus sur un PC lent ou une petite connexion. */
	private static final Duration SETUP_LIMIT = Duration.ofMinutes(30);
	/** Dossier de l'installateur et de ses journaux, retiré à la fin. */
	private static final String WORK = ".installation";
	private static final String MINECRAFT_JAR = "server.jar";
	private static final int DELETE_TRIES = 30;
	private static final long DELETE_PAUSE = Duration.ofMillis(100).toNanos();

	private final Sources sources;
	private final Duration limit;
	private final String gameVersion;
	private final Path directory;
	private final Path java;
	private final Progress progress;

	private Installer(Sources sources, Duration limit, String gameVersion, Path directory, Path java, Progress progress) {
		this.sources = sources;
		this.limit = limit;
		this.gameVersion = gameVersion;
		this.directory = directory.toAbsolutePath().normalize();
		this.java = java;
		this.progress = progress;
	}

	/** Les serveurs qui existent pour cette version, le plus conseillé d'abord. Ne demande rien au réseau. */
	public static List<Choice> choices(String gameVersion, boolean neoForge) {
		Release release = RELEASES.get(gameVersion);
		// Une version plus récente que le mod : ces deux-là suivent presque toujours, et l'installation dira si ce n'est pas le cas.
		if (release == null) return List.of(choice(Flavor.PAPER, false), choice(Flavor.VANILLA, false));
		List<Choice> choices = new ArrayList<>();
		if (release.paper != State.NONE) choices.add(choice(Flavor.PAPER, release.paper == State.STABLE));
		choices.add(neoForge ? choice(Flavor.NEOFORGE, release.neoForge == State.STABLE) : choice(Flavor.FABRIC, true));
		choices.add(choice(Flavor.VANILLA, true));
		return List.copyOf(choices);
	}

	private static Choice choice(Flavor flavor, boolean stable) {
		return new Choice(flavor, flavor.kind, flavor.brand, stable);
	}

	/**
	 * Télécharge et prépare le serveur dans ce dossier, qui doit être neuf ou vide ; il le redevient en cas d'échec.
	 * N'accepte jamais le contrat de Minecraft : pour Mojang, télécharger son serveur vaut accord, le joueur doit donc l'avoir accepté avant.
	 *
	 * @param java pour les serveurs livrés avec un installateur
	 */
	public static Found install(Choice choice, String gameVersion, Path directory, Path java, Progress progress) throws ServerException {
		return install(Sources.OFFICIAL, SETUP_LIMIT, choice, gameVersion, directory, java, progress);
	}

	static Found install(Sources sources, Duration limit, Choice choice, String gameVersion, Path directory, Path java, Progress progress)
			throws ServerException {
		return new Installer(sources, limit, gameVersion, directory, java, progress).install(choice.flavor);
	}

	private Found install(Flavor flavor) throws ServerException {
		if (!VERSION.matcher(gameVersion).matches()) throw new ServerException(Reason.NOT_AVAILABLE, "version du jeu inconnue");
		// Java lit mal un programme placé dans un tel dossier, et Paper refuse d'y démarrer.
		if (directory.toString().contains("!") || flavor == Flavor.PAPER && directory.toString().contains("+")) {
			throw new ServerException(Reason.FILES, "le chemin du dossier contient « ! » ou « + »");
		}
		boolean created = prepare();
		boolean done = false;
		try {
			progress.check();
			progress.at(Progress.Step.LOOKING, flavor.brand + " " + gameVersion);
			Launch launch = switch (flavor) {
				case PAPER -> paper();
				case VANILLA -> vanilla();
				case FABRIC -> fabric();
				case NEOFORGE -> neoForge();
			};
			progress.check();
			done = true;
			return new Found(directory, launch, flavor.kind, flavor.brand, gameVersion);
		} catch (IllegalStateException | ClassCastException | NullPointerException | UnsupportedOperationException | NumberFormatException e) {
			// C'est ainsi que Gson signale un champ absent ou d'un autre type.
			throw new ServerException(Reason.NETWORK, "réponse inattendue du site de " + flavor.publisher, e);
		} finally {
			// Le dossier était vide : tout ce qu'il contient vient d'ici.
			delete(done ? directory.resolve(WORK) : directory, done || created);
		}
	}

	/** Renvoie vrai si le dossier vient d'être créé. */
	private boolean prepare() throws ServerException {
		try {
			if (!Files.exists(directory)) {
				Files.createDirectories(directory);
				return true;
			}
			try (DirectoryStream<Path> content = Files.newDirectoryStream(directory)) {
				if (content.iterator().hasNext()) throw new ServerException(Reason.FILES, "ce dossier n'est pas vide");
			}
			return false;
		} catch (ServerException e) {
			throw e;
		} catch (IOException e) {
			throw new ServerException(Reason.FILES, "dossier inutilisable : " + e.getMessage(), e);
		}
	}

	/** Un reste ne gêne pas le serveur ; après un échec, le joueur choisira un autre dossier. */
	private static void delete(Path root, boolean itself) {
		// Sous Windows, le fichier d'un programme qui vient d'être arrêté reste parfois occupé un instant.
		for (int i = 0; i < DELETE_TRIES && !deleted(root, itself); i++) LockSupport.parkNanos(DELETE_PAUSE);
	}

	private static boolean deleted(Path root, boolean itself) {
		if (!Files.exists(root)) return true;
		try {
			Files.walkFileTree(root, new SimpleFileVisitor<>() {
				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
					Files.delete(file);
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult postVisitDirectory(Path visited, IOException e) throws IOException {
					if (itself || !visited.equals(root)) Files.delete(visited);
					return FileVisitResult.CONTINUE;
				}
			});
			return true;
		} catch (IOException e) {
			return false;
		}
	}

	// ---- Paper ----

	private Launch paper() throws ServerException {
		JsonArray builds = Web.json(sources.paper() + "/projects/paper/versions/" + gameVersion + "/builds").getAsJsonArray();
		JsonObject best = null;
		for (JsonElement element : builds) {
			JsonObject build = element.getAsJsonObject();
			if (best == null || channel(build) < channel(best) || channel(build) == channel(best) && number(build) > number(best)) best = build;
		}
		if (best == null) throw new ServerException(Reason.NOT_AVAILABLE, "aucun Paper pour " + gameVersion);
		JsonObject file = best.getAsJsonObject("downloads").getAsJsonObject("server:default");
		Web.Hash hash = sha256(file.getAsJsonObject("checksums").get("sha256").getAsString());
		Web.file(Sources.check(file.get("url").getAsString(), sources.paperFiles()), directory.resolve("paper.jar"), hash, progress);
		return Launch.jar("paper.jar");
	}

	/** Un canal que l'on ne connaît pas encore passe après les autres. */
	private static int channel(JsonObject build) {
		int index = PAPER_CHANNELS.indexOf(build.get("channel").getAsString());
		return index < 0 ? PAPER_CHANNELS.size() : index;
	}

	private static int number(JsonObject build) {
		return build.get("id").getAsInt();
	}

	// ---- Mojang ----

	private Launch vanilla() throws ServerException {
		downloadMinecraft();
		return Launch.jar(MINECRAFT_JAR);
	}

	private void downloadMinecraft() throws ServerException {
		JsonArray versions = Web.json(sources.mojang() + "/mc/game/version_manifest_v2.json").getAsJsonObject().getAsJsonArray("versions");
		String details = null;
		for (JsonElement version : versions) {
			if (version.getAsJsonObject().get("id").getAsString().equals(gameVersion)) details = version.getAsJsonObject().get("url").getAsString();
		}
		if (details == null) throw new ServerException(Reason.NOT_AVAILABLE, "Mojang ne connaît pas " + gameVersion);
		progress.check();
		JsonObject file = Web.json(Sources.check(details, sources.mojangFiles())).getAsJsonObject().getAsJsonObject("downloads").getAsJsonObject("server");
		if (file == null) throw new ServerException(Reason.NOT_AVAILABLE, "aucun serveur de Mojang pour " + gameVersion);
		Path target = directory.resolve(MINECRAFT_JAR);
		Web.file(Sources.check(file.get("url").getAsString(), sources.mojangFiles()), target, hash("SHA-1", file.get("sha1").getAsString(), 40), progress);
		try {
			if (Files.size(target) == file.get("size").getAsLong()) return;
		} catch (IOException e) {
			throw new ServerException(Reason.FILES, MINECRAFT_JAR + " illisible", e);
		}
		throw new ServerException(Reason.CHECKSUM_MISMATCH, MINECRAFT_JAR + " n'a pas la taille annoncée");
	}

	// ---- Fabric ----

	/**
	 * Par l'installateur, dont l'empreinte est publiée. Celle du lanceur tout prêt de Fabric ne l'est pas : il est fabriqué à la demande.
	 */
	private Launch fabric() throws ServerException {
		boolean known = false;
		for (JsonElement game : Web.json(sources.fabricMeta() + "/versions/game").getAsJsonArray()) {
			known |= game.getAsJsonObject().get("version").getAsString().equals(gameVersion);
		}
		if (!known) throw new ServerException(Reason.NOT_AVAILABLE, "aucun Fabric pour " + gameVersion);
		progress.check();
		String loader = latestFabric("loader");
		progress.check();
		String installer = latestFabric("installer");
		progress.check();
		Path jar = downloadInstaller(sources.fabricMaven() + "/net/fabricmc/fabric-installer/" + installer + "/", "fabric-installer-" + installer + ".jar");
		// Pris ici plutôt que par l'installateur : le joueur voit le téléchargement avancer et peut l'arrêter.
		downloadMinecraft();
		progress.at(Progress.Step.INSTALLING, "Fabric " + loader);
		String launcher = "fabric-server-launch.jar";
		SetupProcess.run(java, jar, List.of("server", "-dir", "..", "-mcversion", gameVersion, "-loader", loader), directory.resolve(launcher), limit,
				progress, line -> { });
		return Launch.jar(launcher);
	}

	private String latestFabric(String part) throws ServerException {
		for (JsonElement element : Web.json(sources.fabricMeta() + "/versions/" + part).getAsJsonArray()) {
			JsonObject version = element.getAsJsonObject();
			if (version.get("stable").getAsBoolean()) return version(version.get("version").getAsString());
		}
		throw new ServerException(Reason.NOT_AVAILABLE, "aucune version stable de Fabric");
	}

	// ---- NeoForge ----

	private Launch neoForge() throws ServerException {
		String series = neoForgeSeries(gameVersion);
		String latest = version(Web.json(sources.neoForge() + "/api/maven/latest/version/releases/net/neoforged/neoforge?filter=" + series)
				.getAsJsonObject().get("version").getAsString());
		if (!latest.startsWith(series)) throw new ServerException(Reason.NETWORK, "NeoForge répond " + latest + " au lieu de " + series);
		progress.check();
		String name = "neoforge-" + latest + "-installer.jar";
		Path jar = downloadInstaller(sources.neoForge() + "/releases/net/neoforged/neoforge/" + latest + "/", name);
		progress.at(Progress.Step.INSTALLING, "NeoForge " + latest);
		boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
		String arguments = "libraries/net/neoforged/neoforge/" + latest + (windows ? "/win_args.txt" : "/unix_args.txt");
		SetupProcess.run(java, jar, List.of("--installServer", ".."), directory.resolve(arguments), limit, progress, follow(jar));
		return new Launch(List.of("@user_jvm_args.txt"), List.of("@" + arguments));
	}

	/**
	 * Suit l'installateur de NeoForge d'après ce qu'il affiche : chaque bibliothèque, puis chaque transformation du jeu.
	 * Son .jar dit combien il y en aura.
	 */
	private Consumer<String> follow(Path installer) {
		int libraries;
		int steps = 0;
		try (Jar jar = Jar.open(installer)) {
			JsonObject profile = JsonParser.parseString(jar.text("install_profile.json")).getAsJsonObject();
			libraries = profile.getAsJsonArray("libraries").size()
					+ JsonParser.parseString(jar.text("version.json")).getAsJsonObject().getAsJsonArray("libraries").size();
			for (JsonElement step : profile.getAsJsonArray("processors")) {
				JsonArray sides = step.getAsJsonObject().getAsJsonArray("sides");
				if (sides == null || sides.contains(new JsonPrimitive("server"))) steps++;
			}
		} catch (IOException | RuntimeException e) {
			// Présenté autrement : l'installation marche quand même, sans pourcentage.
			return line -> { };
		}
		int[] seen = new int[2];
		int[] total = { Math.max(1, libraries), Math.max(1, steps) };
		return line -> {
			if (line.startsWith("Considering library ")) seen[0]++;
			else if (line.startsWith("MainClass: ")) seen[1]++;
			else return;
			progress.part(Math.min(1, (double) seen[0] / total[0]) / 2 + Math.min(1, (double) seen[1] / total[1]) / 2);
		};
	}

	/** NeoForge reprend le numéro du jeu : 21.1.x pour 1.21.1, 26.4.1.x pour 26.4.1. Le point final écarte 21.10 et 21.11. */
	static String neoForgeSeries(String gameVersion) throws ServerException {
		if (!gameVersion.matches("\\d+\\.\\d+(\\.\\d+)?")) throw new ServerException(Reason.NOT_AVAILABLE, "aucun NeoForge pour " + gameVersion);
		String series = gameVersion.startsWith("1.") ? gameVersion.substring(2) : gameVersion;
		return series + (gameVersion.chars().filter(c -> c == '.').count() == 1 ? ".0." : ".");
	}

	// ---- Contrôles ----

	private Path downloadInstaller(String folder, String name) throws ServerException {
		Web.Hash hash = sha256(Web.text(folder + name + ".sha256"));
		Path jar = directory.resolve(WORK).resolve(name);
		Web.file(folder + name, jar, hash, progress);
		return jar;
	}

	private static String version(String text) throws ServerException {
		if (!VERSION.matcher(text).matches()) throw new ServerException(Reason.NETWORK, "numéro de version inattendu");
		return text;
	}

	private static Web.Hash sha256(String published) throws ServerException {
		return hash("SHA-256", published, 64);
	}

	/** Sans empreinte lisible, rien n'est téléchargé. */
	private static Web.Hash hash(String algorithm, String published, int length) throws ServerException {
		String hex = published.strip();
		if (!hex.matches("[0-9A-Fa-f]{" + length + "}")) throw new ServerException(Reason.NETWORK, "empreinte illisible");
		return new Web.Hash(algorithm, hex);
	}
}
