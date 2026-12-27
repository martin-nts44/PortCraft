package portcraft.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

import portcraft.server.Installer.Choice;
import portcraft.server.Installer.Flavor;
import portcraft.server.Progress.Step;
import portcraft.server.ServerException.Reason;

/** Crée un serveur de bout en bout, dans un dossier neuf. Si une étape rate, ce dossier est retiré : rien ne reste à moitié fait. */
public final class Setup {
	private static final String MARK = "portcraft-a-inscrire.properties";
	private static final int FIRST_PORT = 25565;
	private static final int LAST_PORT = 25664;
	private static final int MAX_FOLDER_NAME = 32;
	/** Windows garde quelques instants les fichiers d'un programme qu'on vient d'arrêter. */
	private static final int DISCARD_ATTEMPTS = 10;
	private static final long LITTLE_ROOM = 16L * 1024 * 1024;
	private static final Program PURPUR = new Program("Purpur", "PurpurMC", "MIT, GPL-3.0", "https://github.com/PurpurMC/Purpur");
	private static final Pattern LOADER_MAIN = Pattern.compile("(?:net\\.fabricmc|org\\.quiltmc|net\\.minecraftforge|net\\.neoforged)\\.");
	/** Windows refuse ces noms, quel que soit le dossier. */
	private static final String RESERVED = "(?i)con|prn|aux|nul|com\\d|lpt\\d";
	/** Les versions du jeu qui parlent le même langage : l'une peut rejoindre l'autre. */
	private static final List<Set<String>> TWINS = List.of(Set.of("1.21", "1.21.1"), Set.of("1.21.2", "1.21.3"), Set.of("1.21.7", "1.21.8"),
			Set.of("1.21.9", "1.21.10"), Set.of("26.1", "26.1.1", "26.1.2"));

	/**
	 * Tout ce que le joueur a choisi.
	 *
	 * @param choice le serveur à télécharger, ou {@code null} si {@code jar} est donné
	 * @param jar un serveur que le joueur a déjà : copié, jamais déplacé
	 * @param world la survie solo à copier, ou {@code null} pour un monde neuf
	 * @param host pour qu'il retrouve sur le serveur son inventaire et sa place dans le monde copié
	 * @param mods à copier dans le dossier de mods du serveur
	 * @param otherVersions vrai pour accepter aussi des amis d'une autre version du jeu, voir {@link OtherVersions}
	 * @param additions le reste de ce que le joueur a coché
	 * @param agreed vrai si le joueur vient d'accepter le contrat de Minecraft : sans cela, rien n'est téléchargé
	 */
	public record Plan(String name, Choice choice, Path jar, String gameVersion, int memoryMb, Path world, Worlds.Host host, List<Path> mods, boolean luckPerms,
			boolean otherVersions, Set<Addition> additions, boolean agreed) {
		public Plan {
			mods = List.copyOf(mods);
			additions = Set.copyOf(additions);
		}

		/** Sans amis d'une autre version. */
		public Plan(String name, Choice choice, Path jar, String gameVersion, int memoryMb, Path world, Worlds.Host host, List<Path> mods,
				boolean luckPerms, boolean agreed) {
			this(name, choice, jar, gameVersion, memoryMb, world, host, mods, luckPerms, false, Set.of(), agreed);
		}
	}

	/**
	 * Le serveur créé.
	 *
	 * @param luckPerms ce qu'il faut savoir sur LuckPerms, ou {@code null} s'il n'est pas installé
	 * @param missing pourquoi LuckPerms manque alors que le joueur le voulait, ou {@code null}
	 * @param otherVersions ce qu'il faut savoir sur les outils installés pour les autres versions du jeu, ou {@code null}
	 * @param sameVersionOnly pourquoi ces outils manquent alors que le joueur les voulait, ou {@code null}
	 * @param additions les autres ajouts voulus, installés ou non
	 */
	public record Done(SavedServer server, Modrinth.Installed luckPerms, ServerException missing, Modrinth.Installed otherVersions,
			ServerException sameVersionOnly, Map<Addition, Added> additions) {
	}

	/** Un programme que Portcraft n'a pas écrit, à présenter au joueur avant de le télécharger. */
	public record Program(String name, String publisher, String license, String page) {
	}

	/** Les étapes que font d'autres classes. Les tests les remplacent, pour ne rien télécharger. */
	interface Steps {
		Found install(Choice choice, String gameVersion, Path directory, Path java, Progress progress) throws ServerException;

		Found recognize(Path jar) throws ServerException;

		void copyWorld(Path save, SavedServer server, Worlds.Host host, Progress progress) throws ServerException;

		void copyMods(List<Path> mods, SavedServer server, Progress progress) throws ServerException;

		Modrinth.Installed installLuckPerms(SavedServer server, Progress progress) throws ServerException;

		Modrinth.Installed installOtherVersions(SavedServer server, Progress progress) throws ServerException;

		Modrinth.Installed installAddition(Addition addition, SavedServer server, Progress progress) throws ServerException;
	}

	private interface Extra {
		Modrinth.Installed install(SavedServer server, Progress progress) throws ServerException;
	}

	/** Un ajout voulu par le joueur : installé, ou la raison de son absence. L'un des deux est {@code null}. */
	public record Added(Modrinth.Installed installed, ServerException missing) {
	}

	private static final Steps REAL = new Steps() {
		@Override
		public Found install(Choice choice, String gameVersion, Path directory, Path java, Progress progress) throws ServerException {
			return Installer.install(choice, gameVersion, directory, java, progress);
		}

		@Override
		public Found recognize(Path jar) throws ServerException {
			return Setup.recognize(jar);
		}

		@Override
		public void copyWorld(Path save, SavedServer server, Worlds.Host host, Progress progress) throws ServerException {
			Worlds.toServer(save, server, host, progress);
		}

		@Override
		public void copyMods(List<Path> mods, SavedServer server, Progress progress) throws ServerException {
			ModCopy.copy(mods, server, progress);
		}

		@Override
		public Modrinth.Installed installLuckPerms(SavedServer server, Progress progress) throws ServerException {
			return LuckPerms.install(server, progress);
		}

		@Override
		public Modrinth.Installed installOtherVersions(SavedServer server, Progress progress) throws ServerException {
			return OtherVersions.install(server, progress);
		}

		@Override
		public Modrinth.Installed installAddition(Addition addition, SavedServer server, Progress progress) throws ServerException {
			return addition.install(server, progress);
		}
	};

	private Setup() {
	}

	/** Vrai si un joueur de cette version peut entrer sur un serveur de l'autre. */
	public static boolean canJoin(String game, String server) {
		return game.equals(server) || TWINS.stream().anyMatch(twins -> twins.contains(game) && twins.contains(server));
	}

	/** Vrai si ce type de serveur ne démarrerait pas dans ce dossier : ceux à plugins refusent tout chemin avec « ! » ou « + ». */
	public static boolean refuses(Path servers, ServerKind kind) {
		String path = servers.toAbsolutePath().toString();
		return kind.plugins() && (path.contains("!") || path.contains("+"));
	}

	/** Qui fait ce serveur, d'après son nom, ou {@code null} si Portcraft n'en sait rien. */
	public static Program maker(String brand) {
		for (Program program : List.of(Hybrids.ARCLIGHT, Hybrids.YOUER, PURPUR)) if (program.name.equalsIgnoreCase(brand)) return program;
		for (Flavor flavor : Flavor.values()) {
			if (flavor.name().equalsIgnoreCase(brand)) return new Program(brand, flavor.publisher(), flavor.license(), flavor.page());
		}
		return null;
	}

	/**
	 * Reconnaît un serveur qui tient en un seul fichier, où qu'il soit rangé : l'assistant ne copie que lui. Un morceau d'un serveur déjà
	 * installé est refusé, avec la raison {@link Reason#INSTALLER}. Bloquant : hors du fil du jeu.
	 */
	public static Found recognize(Path jar) throws ServerException {
		Found found = Inspector.inspect(jar);
		String name = jar.getFileName().toString();
		if (!found.launch().equals(Launch.jar(name)) || needsItsFolder(jar)) throw new ServerException(Reason.INSTALLER, name + " ne marche pas sans le reste de son dossier");
		return found;
	}

	/** Le lanceur que pose l'installateur de Fabric, de Quilt ou de Forge : il cherche ses bibliothèques à côté de lui. */
	private static boolean needsItsFolder(Path file) throws ServerException {
		try (Jar jar = Jar.open(file)) {
			return jar != null && LOADER_MAIN.matcher(jar.manifest("Main-Class")).lookingAt() && jar.manifest("Class-Path").contains("libraries/");
		}
	}

	/**
	 * Ce que la création va télécharger.
	 *
	 * @param choice {@code null} pour un fichier que le joueur a déjà
	 * @param kind avec {@code brand}, ce qu'est ce serveur : sur Fabric, les ajouts en demandent d'autres
	 */
	public static List<Program> programs(Choice choice, ServerKind kind, String brand, boolean luckPerms, boolean otherVersions, Set<Addition> additions) {
		List<Program> all = new ArrayList<>();
		if (choice != null) {
			Flavor flavor = choice.flavor();
			all.add(new Program(choice.brand(), flavor.publisher(), flavor.license(), flavor.page()));
		}
		boolean fabric = kind == ServerKind.MODS && "fabric".equals(Modrinth.loader(brand));
		if (luckPerms) all.add(new Program("LuckPerms", "Luck", "MIT", "https://luckperms.net/"));
		if (otherVersions) {
			if (fabric) all.add(new Program("ViaFabric", "ViaVersion", "GPL-3.0", "https://modrinth.com/mod/viafabric"));
			all.add(new Program("ViaVersion", "ViaVersion", "GPL-3.0", "https://modrinth.com/plugin/viaversion"));
			all.add(new Program("ViaBackwards", "ViaVersion", "GPL-3.0", "https://modrinth.com/plugin/viabackwards"));
		}
		if (fabric && (luckPerms || otherVersions)) {
			all.add(new Program("Fabric API", "FabricMC", "Apache-2.0", "https://modrinth.com/mod/fabric-api"));
		}
		for (Addition addition : Addition.values()) if (additions.contains(addition)) all.add(addition.program(kind));
		return all;
	}

	/**
	 * Crée le serveur et l'ajoute à la liste du joueur. Bloquant : hors du fil du jeu.
	 *
	 * @param servers où Portcraft range les serveurs qu'il installe
	 */
	public static Done create(Plan plan, Path servers, Path java, ServerBook book, Progress progress) throws ServerException {
		return create(plan, servers, java, book, progress, REAL);
	}

	static Done create(Plan plan, Path servers, Path java, ServerBook book, Progress progress, Steps steps) throws ServerException {
		if (!plan.agreed) throw new ServerException(Reason.EULA, "contrat pas encore accepté");
		// Avant de télécharger quoi que ce soit pour un monde que ce serveur abîmerait.
		if (plan.world != null && Worlds.isTooNew(plan.world, draft(plan, servers))) throw new ServerException(Reason.WORLD_TOO_NEW, "monde plus récent");
		Path home = null;
		boolean complete = false;
		// Tout se prépare sous un nom provisoire : si le jeu se ferme au milieu, le lancement suivant saura que ce dossier ne vaut rien.
		try (WorkFolder work = WorkFolder.create(servers, folder -> book.in(folder) != null)) {
			Path directory = work.path();
			Found found = plan.jar == null ? steps.install(plan.choice, plan.gameVersion, directory, java, progress)
					: bring(plan.jar, directory, progress, steps);
			SavedServer server = new SavedServer("neuf", plan.name, directory, found.launch(), found.kind(), found.brand(),
					found.gameVersion() == null ? plan.gameVersion : found.gameVersion(), plan.memoryMb, true);
			Eula.accept(directory);
			writeSettings(plan, server);
			// Après nos réglages : la copie y reporte la difficulté, le mode de jeu et le reste de ce que le solo permettait.
			if (plan.world != null) steps.copyWorld(plan.world, server, plan.host, progress);
			if (found.kind().mods() && !plan.mods.isEmpty()) steps.copyMods(plan.mods, server, progress);
			Added luckPerms = add(plan.luckPerms, steps::installLuckPerms, server, progress);
			Added otherVersions = add(plan.otherVersions, steps::installOtherVersions, server, progress);
			Map<Addition, Added> additions = new EnumMap<>(Addition.class);
			for (Addition addition : Addition.values()) {
				if (plan.additions.contains(addition)) additions.put(addition, add(true, (to, on) -> steps.installAddition(addition, to, on), server, progress));
			}
			// Les serveurs ne notent que des chemins relatifs à leur dossier : changer son nom avant le premier lancement ne casse rien.
			mark(directory, plan.name, plan.memoryMb, directory.getFileName().toString());
			home = settle(work, servers, plan.name, progress);
			SavedServer saved = book.add(plan.name, new Found(home, found.launch(), found.kind(), found.brand(), found.gameVersion()), plan.memoryMb, true);
			complete = true;
			unmark(home);
			return new Done(saved, luckPerms.installed, luckPerms.missing, otherVersions.installed, otherVersions.missing, additions);
		} catch (ServerException e) {
			throw e;
		} catch (IOException e) {
			// Une annulation interrompt aussi une lecture ou une écriture en cours.
			progress.check();
			throw new ServerException(servers.toFile().getUsableSpace() < LITTLE_ROOM ? Reason.DISK_FULL : Reason.FILES, e.toString(), e);
		} finally {
			if (!complete && home != null) {
				discard(servers, home);
				book.drop(home);
			}
		}
	}

	private static Added add(boolean wanted, Extra extra, SavedServer server, Progress progress) throws ServerException {
		if (!wanted) return new Added(null, null);
		try {
			return new Added(extra.install(server, progress), null);
		} catch (ServerException | RuntimeException e) {
			// Une annulation arrête tout. Sinon le serveur est gardé : ce qui manque s'ajoute aussi plus tard.
			progress.check();
			return new Added(null, e instanceof ServerException known ? known : new ServerException(Reason.FILES, "ajout imprévu", e));
		}
	}

	/** Le futur serveur, tel qu'on le connaît avant de l'installer : de quoi comparer sa version à celle d'un monde. */
	private static SavedServer draft(Plan plan, Path servers) {
		Launch launch = plan.jar == null ? new Launch(List.of(), List.of()) : Launch.jar(plan.jar.toAbsolutePath().toString());
		return new SavedServer("neuf", plan.name, servers, launch, plan.choice == null ? ServerKind.HYBRID : plan.choice.kind(), "", plan.gameVersion,
				plan.memoryMb, true);
	}

	/** Donne au serveur terminé le dossier qui porte son nom, suivi d'un numéro si ce nom est déjà pris. */
	private static Path settle(WorkFolder work, Path servers, String name, Progress progress) throws IOException {
		String wanted = folderName(name);
		for (int i = 1; ; i++) {
			Path home = servers.resolve(i == 1 ? wanted : wanted + "-" + i);
			if (Files.exists(home, LinkOption.NOFOLLOW_LINKS)) continue;
			try {
				work.place(home, progress);
				return home;
			} catch (IOException e) {
				// Un autre jeu ouvert a pu prendre ce nom à l'instant.
				if (e instanceof ServerException || !Files.exists(home, LinkOption.NOFOLLOW_LINKS)) throw e;
			}
		}
	}

	/**
	 * À appeler au lancement du jeu : après une fermeture ou un plantage, retire ce qui est à moitié fait et remet dans la liste ce qui
	 * est terminé. Rend la main aussitôt.
	 */
	public static void cleanUp(Path servers, ServerBook book) {
		Thread.ofPlatform().daemon().name("portcraft-menage").start(() -> {
			listForgotten(servers, book);
			removeLeftovers(servers, book);
		});
	}

	/**
	 * Une note dans un serveur terminé mais pas encore dans la liste. Sans elle, un dossier hors de la liste est un serveur que le joueur a
	 * retiré lui-même : il ne doit pas y revenir.
	 */
	static void mark(Path directory, String name, int memoryMb, String work) throws IOException {
		Properties note = new Properties();
		note.setProperty("name", name);
		note.setProperty("memoryMb", Integer.toString(memoryMb));
		note.setProperty("work", work);
		try (OutputStream out = Files.newOutputStream(directory.resolve(MARK))) {
			note.store(out, null);
		}
	}

	private static void unmark(Path directory) {
		try {
			Files.deleteIfExists(directory.resolve(MARK));
		} catch (IOException e) {
			// Le lancement suivant réessaiera : le serveur est déjà dans la liste.
		}
	}

	/** Remet dans la liste les serveurs terminés que le jeu n'a pas eu le temps d'y inscrire. */
	static void listForgotten(Path servers, ServerBook book) {
		try (DirectoryStream<Path> all = Files.newDirectoryStream(servers, folder -> Files.isRegularFile(folder.resolve(MARK), LinkOption.NOFOLLOW_LINKS))) {
			for (Path folder : all) {
				if (folder.getFileName().toString().startsWith(WorkFolder.START) || !Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) continue;
				try {
					listForgotten(servers, folder, book);
				} catch (IOException | IllegalArgumentException e) {
					// Note ou serveur illisible : le dossier reste où il est, et le lancement suivant réessaiera.
				}
			}
		} catch (IOException | DirectoryIteratorException e) {
			// Aucun serveur, ou disque illisible.
		}
	}

	private static void listForgotten(Path servers, Path folder, ServerBook book) throws IOException {
		if (book.in(folder) == null) {
			Properties note = new Properties();
			try (InputStream in = Files.newInputStream(folder.resolve(MARK))) {
				note.load(in);
			}
			// Un autre jeu ouvert vient peut-être de le terminer, et va l'inscrire lui-même.
			if (WorkFolder.inUse(servers, note.getProperty("work", ""))) return;
			Found found = Inspector.inspect(folder);
			book.add(note.getProperty("name", ""), found, Math.max(Memory.LEAST, Integer.parseInt(note.getProperty("memoryMb", ""))), true);
		}
		unmark(folder);
	}

	/** Les créations interrompues, puis les ajouts de plugins ou de mods interrompus dans les serveurs que Portcraft a créés. */
	static void removeLeftovers(Path servers, ServerBook book) {
		WorkFolder.cleanUp(servers, folder -> book.in(folder) != null);
		try (DirectoryStream<Path> all = Files.newDirectoryStream(servers, file -> Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS))) {
			for (Path server : all) WorkFolder.cleanUp(server, left -> false);
		} catch (IOException | DirectoryIteratorException e) {
			// Aucun serveur, ou disque illisible : rien à retirer.
		}
	}

	/** Copie le serveur du joueur dans le dossier neuf ; son fichier à lui ne bouge pas. */
	private static Found bring(Path jar, Path directory, Progress progress, Steps steps) throws IOException {
		String name = jar.getFileName().toString();
		progress.at(Step.COPYING, name);
		// Certains serveurs se reconnaissent à leur nom : il est gardé tant qu'il ne contient rien de gênant pour Java.
		Path copy = directory.resolve(name.matches("[A-Za-z0-9._-]{1,100}\\.jar") ? name : "server.jar");
		long total = Math.max(1, Files.size(jar));
		long done = 0;
		try (InputStream in = Files.newInputStream(jar); OutputStream out = Files.newOutputStream(copy)) {
			byte[] buffer = new byte[256 * 1024];
			int read;
			while ((read = in.read(buffer)) >= 0) {
				progress.check();
				out.write(buffer, 0, read);
				done += read;
				progress.part((double) done / total);
			}
		}
		return steps.recognize(copy);
	}

	private static void writeSettings(Plan plan, SavedServer server) throws IOException {
		ServerProperties properties = ServerProperties.load(server.directory());
		properties.set("motd", plan.name.replaceAll("[\\p{C}§]", "").strip());
		// Seul le relais de Portcraft mène au serveur : rien n'est ouvert sur le réseau de la maison.
		properties.set("server-ip", "127.0.0.1");
		properties.set("server-port", Integer.toString(freePort()));
		properties.set("enable-rcon", "false");
		properties.set("enable-query", "false");
		// Par le relais, tout le monde arrive de 127.0.0.1 : ce contrôle refuserait les amis.
		properties.set("prevent-proxy-connections", "false");
		// Un compte hors ligne ne peut pas être vérifié : l'hôte lui-même resterait dehors. Portcraft contrôle alors le pseudo de ses invités.
		properties.set("online-mode", Boolean.toString(!plan.additions.contains(Addition.OFFLINE_ACCOUNTS)));
		// Vrai par défaut depuis la 26.3. C'est Portcraft qui demande à l'hôte qui peut entrer.
		properties.set("white-list", "false");
		// Sinon, seul l'hôte pourrait construire autour du point d'apparition, comme jamais en solo.
		properties.set("spawn-protection", "0");
		// Le contrôle du vol expulse aussi des joueurs qui n'ont que du retard ou un mod.
		properties.set("allow-flight", "true");
		if (plan.world == null) properties.set("difficulty", "normal");
		properties.save();

		if (server.kind().plugins()) {
			// Paper et la plupart des plugins envoient des statistiques, sauf si ce fichier les coupe avant le premier lancement.
			Statistics.send(server, false);
		}
		if (server.brand().toLowerCase(Locale.ROOT).contains("youer")) {
			// Youer retire sinon de lui-même une quarantaine de mods.
			Path config = Files.createDirectories(server.directory().resolve("youer-config"));
			Files.writeString(config.resolve("youer.yml"), "youer:\n  auto_delete_mods: false\n", StandardCharsets.UTF_8);
		}
	}

	/** Le port habituel de Minecraft, ou le premier libre ensuite. */
	static int freePort() throws IOException {
		InetAddress here = InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 });
		for (int port = FIRST_PORT; port <= LAST_PORT; port++) {
			try (ServerSocket socket = new ServerSocket(port, 1, here)) {
				return socket.getLocalPort();
			} catch (IOException e) {
				// Pris par un autre programme : au suivant.
			}
		}
		return FIRST_PORT;
	}

	/** Un nom de dossier sans rien qui gêne Windows, Java ou Paper, tiré du nom du serveur. */
	static String folderName(String name) {
		String plain = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").replaceAll("[^A-Za-z0-9]+", "-");
		if (plain.length() > MAX_FOLDER_NAME) plain = plain.substring(0, MAX_FOLDER_NAME);
		plain = plain.replaceAll("^-|-$", "");
		if (plain.isEmpty()) return "serveur";
		return plain.matches(RESERVED) || plain.startsWith(WorkFolder.START) ? "serveur-" + plain : plain;
	}

	/** Retire un dossier que Portcraft vient de créer, et lui seul : il doit être un vrai dossier, juste sous l'autre. Sans effet s'il n'y est plus. */
	static void discard(Path servers, Path directory) {
		boolean interrupted = Thread.interrupted();
		try {
			for (int i = 0; i < DISCARD_ATTEMPTS; i++) {
				try {
					if (!directory.toRealPath().equals(servers.toRealPath().resolve(directory.getFileName()))) return;
					delete(directory);
					return;
				} catch (IOException e) {
					if (!Files.exists(directory)) return;
					Thread.sleep(300);
				}
			}
		} catch (InterruptedException e) {
			interrupted = true;
		} finally {
			if (interrupted) Thread.currentThread().interrupt();
		}
	}

	private static void delete(Path directory) throws IOException {
		Files.walkFileTree(directory, new SimpleFileVisitor<>() {
			@Override
			public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) throws IOException {
				if (!attributes.isOther()) return FileVisitResult.CONTINUE;
				// Une jonction de Windows mène ailleurs : seul le raccourci est retiré, pas ce qu'il montre.
				Files.delete(folder);
				return FileVisitResult.SKIP_SUBTREE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
				Files.delete(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path folder, IOException failure) throws IOException {
				if (failure != null) throw failure;
				Files.delete(folder);
				return FileVisitResult.CONTINUE;
			}
		});
	}
}
