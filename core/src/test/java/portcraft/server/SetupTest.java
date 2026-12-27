package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import portcraft.server.Installer.Choice;
import portcraft.server.Installer.Flavor;
import portcraft.server.ServerException.Reason;
import portcraft.server.Setup.Done;
import portcraft.server.Setup.Plan;
import portcraft.server.Setup.Program;

class SetupTest {
	private static final Worlds.Host HOST = new Worlds.Host("Hote", new UUID(1, 2));
	private static final Choice PAPER = new Choice(Flavor.PAPER, ServerKind.PLUGINS, "Paper", true);
	private static final Choice FABRIC = new Choice(Flavor.FABRIC, ServerKind.MODS, "Fabric", true);

	@TempDir
	Path root;
	private Path servers;
	private ServerBook book;
	private final Progress progress = new Progress();
	private final FakeSteps steps = new FakeSteps();

	/** De faux serveurs : quelques fichiers, et la liste des étapes demandées. */
	private static final class FakeSteps implements Setup.Steps {
		private final List<String> asked = new ArrayList<>();
		private ServerException atInstall;
		private ServerException atWorld;
		private ServerException atLuckPerms;
		private boolean cancelAtLuckPerms;
		private ServerException atOtherVersions;
		private Addition atAddition;
		private String brand = "Arclight";

		@Override
		public Found install(Choice choice, String gameVersion, Path directory, Path java, Progress progress) throws ServerException {
			asked.add("installe");
			// Rien ne porte encore le nom définitif : une coupure ici ne laisse qu'un dossier provisoire.
			assertTrue(directory.getFileName().toString().startsWith(WorkFolder.START));
			write(directory.resolve("libraries/a/b.jar"));
			if (atInstall != null) throw atInstall;
			return new Found(directory, Launch.jar("s.jar"), choice.kind(), choice.brand(), gameVersion);
		}

		@Override
		public Found recognize(Path jar) {
			asked.add("reconnaît " + jar.getFileName());
			return new Found(jar.getParent(), Launch.jar(jar.getFileName().toString()), ServerKind.HYBRID, brand, null);
		}

		@Override
		public void copyWorld(Path save, SavedServer server, Worlds.Host host, Progress progress) throws ServerException {
			assertEquals(HOST, host);
			asked.add("monde");
			write(server.directory().resolve("world/level.dat"));
			try {
				ServerProperties properties = ServerProperties.load(server.directory());
				assertEquals("127.0.0.1", properties.get("server-ip"));
				properties.set("difficulty", "hard");
				properties.save();
			} catch (IOException e) {
				throw new AssertionError(e);
			}
			if (atWorld != null) throw atWorld;
		}

		@Override
		public void copyMods(List<Path> mods, SavedServer server, Progress progress) {
			asked.add("mods " + mods.size());
		}

		@Override
		public Modrinth.Installed installLuckPerms(SavedServer server, Progress progress) throws ServerException {
			asked.add("luckperms " + server.gameVersion());
			if (cancelAtLuckPerms) progress.cancel();
			if (atLuckPerms != null) throw atLuckPerms;
			return new Modrinth.Installed(List.of(), true, true, List.of());
		}

		@Override
		public Modrinth.Installed installOtherVersions(SavedServer server, Progress progress) throws ServerException {
			asked.add("autres versions");
			if (atOtherVersions != null) throw atOtherVersions;
			return new Modrinth.Installed(List.of(), true, false, List.of());
		}

		@Override
		public Modrinth.Installed installAddition(Addition addition, SavedServer server, Progress progress) throws ServerException {
			asked.add("ajout " + addition);
			if (addition == atAddition) throw new ServerException(Reason.NETWORK, "coupure");
			return new Modrinth.Installed(List.of(), true, true, List.of());
		}

		private static void write(Path file) {
			try {
				Files.createDirectories(file.getParent());
				Files.writeString(file, "x");
			} catch (IOException e) {
				throw new AssertionError(e);
			}
		}
	}

	@BeforeEach
	void prepare() {
		servers = root.resolve("servers");
		book = new ServerBook(root.resolve("servers.json"));
	}

	private static Plan plan(Choice choice, Path jar, Path world, List<Path> mods, boolean luckPerms) {
		return new Plan("Entre amis", choice, jar, "1.21.1", 2048, world, HOST, mods, luckPerms, true);
	}

	private Done create(Plan plan) throws ServerException {
		return Setup.create(plan, servers, Path.of("java"), book, progress, steps);
	}

	private Reason failure(Plan plan) {
		return assertThrows(ServerException.class, () -> create(plan)).reason();
	}

	private List<String> folders() throws IOException {
		if (!Files.exists(servers)) return List.of();
		try (Stream<Path> all = Files.list(servers)) {
			return all.map(path -> path.getFileName().toString()).sorted().toList();
		}
	}

	@Test
	void createsAPluginServerFromASurvival() throws IOException {
		Done done = create(plan(PAPER, null, root.resolve("saves/Survie"), List.of(root.resolve("a.jar")), true));
		// Paper ne charge pas de mods : aucun n'est copié.
		assertEquals(List.of("installe", "monde", "luckperms 1.21.1"), steps.asked);
		assertTrue(done.luckPerms().declared());
		assertNull(done.missing());
		assertEquals(List.of(done.server()), book.all());
		assertEquals(2048, done.server().memoryMb());
		assertTrue(done.server().created());

		Path directory = done.server().directory();
		assertEquals(servers.resolve("Entre-amis"), directory);
		assertTrue(Files.exists(directory.resolve("libraries/a/b.jar")));
		assertEquals(List.of("Entre-amis"), folders());
		assertTrue(Eula.accepted(directory));
		ServerProperties properties = ServerProperties.load(directory);
		assertEquals("Entre amis", properties.get("motd"));
		assertEquals("127.0.0.1", properties.get("server-ip"));
		assertEquals("false", properties.get("prevent-proxy-connections"));
		assertEquals("true", properties.get("online-mode"));
		assertEquals("false", properties.get("white-list"));
		// Ce que la copie du monde a écrit n'est pas écrasé ensuite.
		assertEquals("hard", properties.get("difficulty"));
		assertEquals("enabled: false", Files.readString(directory.resolve("plugins/bStats/config.yml")).strip());
		assertFalse(Files.exists(directory.resolve("youer-config")));
	}

	@Test
	void createsAModServerWithANewWorld() throws IOException {
		Done done = create(plan(FABRIC, null, null, List.of(root.resolve("a.jar"), root.resolve("b.jar")), false));
		assertEquals(List.of("installe", "mods 2"), steps.asked);
		assertEquals("normal", ServerProperties.load(done.server().directory()).get("difficulty"));
		assertFalse(Files.exists(done.server().plugins()));
	}

	@Test
	void nothingHappensWithoutTheAgreement() throws IOException {
		assertEquals(Reason.EULA, failure(new Plan("a", PAPER, null, "1.21.1", 2048, null, HOST, List.of(), true, false)));
		assertEquals(List.of(), steps.asked);
		assertEquals(List.of(), folders());
	}

	@Test
	void aFailureRemovesOnlyTheNewFolder() throws IOException {
		create(plan(PAPER, null, null, List.of(), false));
		steps.atInstall = new ServerException(Reason.NETWORK, "essai");
		assertEquals(Reason.NETWORK, failure(plan(PAPER, null, null, List.of(), false)));
		steps.atInstall = null;
		steps.atWorld = new ServerException(Reason.WORLD_IN_USE, "essai");
		assertEquals(Reason.WORLD_IN_USE, failure(plan(PAPER, null, root, List.of(), false)));
		assertEquals(List.of("Entre-amis"), folders());
		assertEquals(1, book.all().size());
		// Le même nom peut resservir : chaque serveur a son dossier.
		create(plan(PAPER, null, null, List.of(), false));
		assertEquals(List.of("Entre-amis", "Entre-amis-2"), folders());
	}

	@Test
	void cancellingLeavesNothing() throws IOException {
		progress.cancel();
		assertEquals(Reason.CANCELLED, failure(plan(PAPER, null, null, List.of(), true)));
		assertEquals(List.of(), folders());
		assertEquals(List.of(), book.all());
	}

	@Test
	void anInterruptedCreationIsCleanedUpToo() throws IOException {
		Thread.currentThread().interrupt();
		assertEquals(Reason.CANCELLED, failure(plan(PAPER, null, null, List.of(), false)));
		assertTrue(Thread.interrupted());
		assertEquals(List.of(), folders());
	}

	@Test
	void aServerWithoutLuckPermsIsKept() throws IOException {
		steps.atLuckPerms = new ServerException(Reason.NETWORK, "essai");
		Done done = create(plan(PAPER, null, null, List.of(), true));
		assertNull(done.luckPerms());
		assertEquals(Reason.NETWORK, done.missing().reason());
		assertEquals(1, book.all().size());
		steps.cancelAtLuckPerms = true;
		assertEquals(Reason.CANCELLED, failure(plan(PAPER, null, null, List.of(), true)));
		assertEquals(List.of("Entre-amis"), folders());
	}

	@Test
	void acceptsOtherVersionsOnlyIfAsked() throws IOException {
		Plan plan = new Plan("Entre amis", PAPER, null, "1.21.1", 2048, null, HOST, List.of(), true, true, Set.of(), true);
		Done done = create(plan);
		assertEquals(List.of("installe", "luckperms 1.21.1", "autres versions"), steps.asked);
		assertFalse(done.otherVersions().stable());
		assertNull(done.sameVersionOnly());
		steps.atOtherVersions = new ServerException(Reason.NETWORK, "essai");
		done = create(plan);
		assertNull(done.otherVersions());
		assertEquals(Reason.NETWORK, done.sameVersionOnly().reason());
		assertNull(done.missing());
		assertEquals(2, book.all().size());
		assertEquals(List.of("Fabric", "LuckPerms", "ViaFabric", "ViaVersion", "ViaBackwards", "Fabric API"),
				Setup.programs(FABRIC, ServerKind.MODS, "Fabric", true, true, Set.of()).stream().map(Program::name).toList());
		assertEquals(List.of("Paper", "ViaVersion", "ViaBackwards"), Setup.programs(PAPER, ServerKind.PLUGINS, "Paper", false, true, Set.of()).stream().map(Program::name).toList());
		// Un serveur Fabric que le joueur a déjà reçoit les mêmes ajouts : tous doivent être annoncés.
		assertEquals(List.of("LuckPerms", "ViaFabric", "ViaVersion", "ViaBackwards", "Fabric API"),
				Setup.programs(null, ServerKind.MODS, "Fabric", true, true, Set.of()).stream().map(Program::name).toList());
		assertEquals(List.of("ViaVersion", "ViaBackwards"), Setup.programs(null, ServerKind.PLUGINS, "Purpur", false, true, Set.of()).stream().map(Program::name).toList());
	}

	private static Plan with(Choice choice, Addition... additions) {
		return new Plan("Entre amis", choice, null, "1.21.1", 2048, null, HOST, List.of(), false, false, Set.of(additions), true);
	}

	@Test
	void anOfflineHostCanJoinTheirOwnServer() throws IOException {
		Done done = create(with(FABRIC, Addition.OFFLINE_ACCOUNTS));
		assertEquals(List.of("installe", "ajout OFFLINE_ACCOUNTS"), steps.asked);
		ServerProperties properties = ServerProperties.load(done.server().directory());
		assertEquals("false", properties.get("online-mode"));
		// Sans vérification, l'entrée doit rester fermée à tout ce qui ne vient pas du relais.
		assertEquals("127.0.0.1", properties.get("server-ip"));
		assertNull(done.additions().get(Addition.OFFLINE_ACCOUNTS).missing());
	}

	@Test
	void accountsAreCheckedUnlessAskedOtherwise() throws IOException {
		Done done = create(with(FABRIC, Addition.DISTANT_HORIZONS));
		assertEquals("true", ServerProperties.load(done.server().directory()).get("online-mode"));
		assertEquals(Set.of(Addition.DISTANT_HORIZONS), done.additions().keySet());
		assertEquals(Map.of(), create(plan(PAPER, null, null, List.of(), false)).additions());
	}

	@Test
	void aMissingAdditionDoesNotLoseTheServer() throws IOException {
		steps.atAddition = Addition.OFFLINE_ACCOUNTS;
		Done done = create(with(PAPER, Addition.DISTANT_HORIZONS, Addition.OFFLINE_ACCOUNTS));
		assertEquals(Reason.NETWORK, done.additions().get(Addition.OFFLINE_ACCOUNTS).missing().reason());
		assertNull(done.additions().get(Addition.DISTANT_HORIZONS).missing());
		assertEquals(List.of("Entre-amis"), folders());
	}

	@Test
	void announcesTheAdditions() {
		Set<Addition> all = Set.of(Addition.values());
		assertEquals(List.of("Paper", "SkinsRestorer", "Distant Horizons Support"),
				Setup.programs(PAPER, ServerKind.PLUGINS, "Paper", false, false, all).stream().map(Program::name).toList());
		assertEquals(List.of("Fabric", "SkinRestorer", "Distant Horizons"),
				Setup.programs(FABRIC, ServerKind.MODS, "Fabric", false, false, all).stream().map(Program::name).toList());
	}

	@Test
	void usesTheFileThePlayerAlreadyHas() throws IOException {
		Path jar = Files.writeString(root.resolve("youer 1.21.1.jar"), "serveur");
		steps.brand = "Youer";
		Done done = create(plan(null, jar, null, List.of(root.resolve("a.jar")), true));
		assertEquals(List.of("reconnaît server.jar", "mods 1", "luckperms 1.21.1"), steps.asked);
		Path directory = done.server().directory();
		assertEquals("serveur", Files.readString(directory.resolve("server.jar")));
		assertTrue(Files.exists(jar));
		assertTrue(Files.readString(directory.resolve("youer-config/youer.yml")).contains("auto_delete_mods: false"));
		// La version reste inconnue tant que le serveur n'a pas démarré : rien n'est inventé dans sa fiche.
		assertNull(done.server().gameVersion());
	}

	@Test
	void aMissingFileIsExplained() throws IOException {
		assertEquals(Reason.FILES, failure(plan(null, root.resolve("absent.jar"), null, List.of(), false)));
		assertEquals(List.of(), folders());
	}

	@Test
	void aWorldFromTheFutureIsRefusedBeforeAnyDownload() throws IOException {
		Path world = Files.createDirectories(root.resolve("saves/Futur"));
		Files.write(world.resolve("level.dat"), Nbt.of(Map.of("Data", Map.of("DataVersion", 5141, "Version", Map.of("Name", "26.4.1")))).bytes());
		assertEquals(Reason.WORLD_TOO_NEW, failure(plan(PAPER, null, world, List.of(), true)));
		assertEquals(List.of(), steps.asked);
		assertEquals(List.of(), folders());
	}

	@Test
	void aServerThatCannotBeListedIsRemoved() throws IOException {
		// Un fichier à la place du dossier de la liste : elle ne peut pas s'enregistrer.
		book = new ServerBook(Files.writeString(root.resolve("fichier"), "x").resolve("servers.json"));
		assertEquals(Reason.FILES, failure(plan(PAPER, null, null, List.of(), false)));
		assertEquals(List.of(), folders());
		// Sinon la liste montrerait un serveur dont le dossier n'existe plus.
		assertEquals(List.of(), book.all());
	}

	/** Un serveur terminé, que le jeu n'a pas eu le temps d'inscrire. */
	private Path finished(String name, String work) throws IOException {
		Path folder = Files.createDirectories(servers.resolve(name));
		Files.copy(jar("paper.jar", "Main-Class: io.papermc.paperclip.Main"), folder.resolve("paper.jar"));
		if (work != null) Setup.mark(folder, "Été entre amis", 3072, work);
		return folder;
	}

	@Test
	void theNextStartListsAFinishedServer() throws IOException {
		Path forgotten = finished("Ete", WorkFolder.START + "0badcafe");
		// Celui-ci a été retiré de la liste par le joueur : il n'y revient pas.
		finished("Retire", null);
		Setup.listForgotten(servers, book);
		assertEquals(1, book.all().size());
		SavedServer server = book.in(forgotten);
		assertEquals("Été entre amis", server.name());
		assertEquals(3072, server.memoryMb());
		assertEquals("Paper", server.brand());
		assertTrue(server.created());
		try (Stream<Path> files = Files.list(forgotten)) {
			assertEquals(List.of(forgotten.resolve("paper.jar")), files.toList());
		}
		// Retiré ensuite par le joueur, il reste retiré.
		book.remove(server.id());
		Setup.listForgotten(servers, book);
		assertEquals(List.of(), book.all());
	}

	@Test
	void aServerThatAnotherGameIsFinishingIsLeftToIt() throws IOException {
		try (WorkFolder used = WorkFolder.create(servers, left -> false)) {
			finished("Ete", used.path().getFileName().toString());
			Setup.listForgotten(servers, book);
			assertEquals(List.of(), book.all());
		}
		Setup.listForgotten(servers, book);
		assertEquals(1, book.all().size());
	}

	@Test
	void creatingLeavesNoNoteBehind() throws IOException {
		Path directory = create(plan(PAPER, null, null, List.of(), false)).server().directory();
		try (Stream<Path> files = Files.list(directory)) {
			assertTrue(files.noneMatch(file -> file.getFileName().toString().startsWith("portcraft-")));
		}
	}

	@Test
	void cleaningSparesListedAndPlayedServers() throws IOException {
		Path listed = abandoned(servers, "0badcafe");
		book.add("a", new Found(listed, Launch.jar("s.jar"), ServerKind.PLUGINS, "Paper", "1.21.1"), 2048, true);
		Path played = abandoned(servers, "12345678");
		Files.writeString(played.resolve("world/session.lock"), "x");
		Path left = abandoned(servers, "00000000");
		Setup.removeLeftovers(servers, book);
		assertTrue(Files.exists(listed.resolve("world/region/r.0.0.mca")));
		assertTrue(Files.exists(played.resolve("world/region/r.0.0.mca")));
		assertFalse(Files.exists(left));
	}

	/** Comme après un plantage : le dossier et son fichier sont là, mais plus personne ne tient le verrou. */
	private static Path abandoned(Path parent, String id) throws IOException {
		Path folder = Files.createDirectories(parent.resolve(WorkFolder.START + id));
		Files.createDirectories(folder.resolve("world/region"));
		Files.writeString(folder.resolve("world/region/r.0.0.mca"), "x");
		Files.writeString(parent.resolve(WorkFolder.START + id + ".verrou"), "");
		return folder;
	}

	@Test
	void theNextStartRemovesInterruptedCreations() throws IOException {
		Path finished = Files.createDirectories(servers.resolve("Entre-amis/plugins")).getParent();
		abandoned(servers, "0badcafe");
		abandoned(finished, "12345678");
		Path notOurs = Files.createDirectories(servers.resolve(WorkFolder.START + "notes"));
		try (WorkFolder used = WorkFolder.create(servers, left -> false)) {
			Setup.removeLeftovers(servers, book);
			assertTrue(Files.isDirectory(used.path()));
			assertEquals(List.of("Entre-amis", used.path().getFileName().toString(), used.path().getFileName() + ".verrou", notOurs.getFileName().toString()), folders());
		}
		assertEquals(List.of("Entre-amis", notOurs.getFileName().toString()), folders());
		try (Stream<Path> inside = Files.list(finished)) {
			assertEquals(List.of(finished.resolve("plugins")), inside.toList());
		}
	}

	@Test
	void cleaningNeverFollowsLinks() throws IOException {
		Path outside = Files.createDirectories(root.resolve("ailleurs"));
		Files.writeString(outside.resolve("a"), "a");
		Files.createDirectories(servers);
		try {
			Files.createSymbolicLink(servers.resolve(WorkFolder.START + "0badcafe"), outside);
		} catch (IOException e) {
			Assumptions.abort("Windows demande un droit spécial pour créer un lien");
		}
		Files.createSymbolicLink(servers.resolve("lien"), Files.createDirectories(root.resolve("autre")));
		Path elsewhere = abandoned(root.resolve("autre"), "12345678");
		Setup.removeLeftovers(servers, book);
		assertTrue(Files.exists(outside.resolve("a")));
		assertTrue(Files.exists(elsewhere));
	}

	@Test
	void aLockFileJustCreatedIsLeftAlone() throws IOException {
		Files.createDirectories(servers);
		Path recent = Files.writeString(servers.resolve(WorkFolder.START + "0badcafe.verrou"), "");
		Path old = Files.writeString(servers.resolve(WorkFolder.START + "12345678.verrou"), "");
		Files.setLastModifiedTime(old, FileTime.from(Instant.now().minusSeconds(3600)));
		Setup.removeLeftovers(servers, book);
		assertTrue(Files.exists(recent));
		assertFalse(Files.exists(old));
	}

	@Test
	void folderNamesAreSafe() {
		assertEquals("Ma-survie-d-ete", Setup.folderName("Ma survie d'été !"));
		assertEquals("ATM-10", Setup.folderName("../ATM+10\\"));
		assertEquals("serveur", Setup.folderName("世界"));
		assertEquals("serveur", Setup.folderName(" .. "));
		for (String name : List.of("con", "PRN", "Aux", "nul", "COM1", "lpt9", "nul.")) assertTrue(Setup.folderName(name).startsWith("serveur-"), name);
		assertEquals("console", Setup.folderName("console"));
		// Un joueur peut appeler son serveur comme ça : le ménage ne doit pas l'effacer.
		assertEquals("serveur-portcraft-attente-0badcafe", Setup.folderName("portcraft-attente-0badcafe"));
		assertTrue(Setup.folderName("a b".repeat(40)).length() <= 32);
	}

	@Test
	void discardingNeverLeavesTheServersFolder() throws IOException {
		Path outside = Files.createDirectories(root.resolve("ailleurs"));
		Files.writeString(outside.resolve("a"), "a");
		Files.createDirectories(servers);
		Setup.discard(servers, outside);
		Setup.discard(servers, servers);
		assertTrue(Files.exists(outside.resolve("a")));
		assertTrue(Files.exists(servers));
	}

	@Test
	void discardingDoesNotFollowLinks() throws IOException {
		Path outside = Files.createDirectories(root.resolve("ailleurs"));
		Files.writeString(outside.resolve("a"), "a");
		Path made = Files.createDirectories(servers.resolve("neuf"));
		try {
			Files.createSymbolicLink(made.resolve("lien"), outside);
		} catch (IOException e) {
			Assumptions.abort("Windows demande un droit spécial pour créer un lien");
		}
		Setup.discard(servers, made);
		assertFalse(Files.exists(made));
		assertTrue(Files.exists(outside.resolve("a")));
	}

	@Test
	void takesAFreePort() throws IOException {
		try (ServerSocket busy = new ServerSocket(Setup.freePort(), 1, InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }))) {
			assertNotEquals(busy.getLocalPort(), Setup.freePort());
		}
	}

	/** @param manifest les lignes du manifeste, sans la fin */
	private Path jar(String name, String manifest) throws IOException {
		Path file = Files.createDirectories(root.resolve("Telechargements")).resolve(name);
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
			zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
			zip.write((manifest + "\n").getBytes());
			// Seul Paper a ce fichier ; les autres essais n'y gagnent rien.
			if (manifest.contains("paperclip")) zip.putNextEntry(new ZipEntry("META-INF/download-context"));
		}
		return file;
	}

	@Test
	void takesOnlyAServerThatFitsInOneFile() throws IOException {
		Path paper = jar("paper.jar", "Main-Class: io.papermc.paperclip.Main");
		assertEquals(ServerKind.PLUGINS, Setup.recognize(paper).kind());
		// Celui-ci cherche ses bibliothèques à côté de lui : copié seul, il ne démarrerait pas.
		Path piece = jar("fabric-server-launch.jar", "Main-Class: net.fabricmc.loader.impl.launch.server.FabricServerLauncher\nClass-Path: libraries/a.jar");
		assertEquals(Reason.INSTALLER, assertThrows(ServerException.class, () -> Setup.recognize(piece)).reason());
		Path installer = jar("neoforge-installer.jar", "Main-Class: net.minecraftforge.installer.SimpleInstaller");
		assertEquals(Reason.INSTALLER, assertThrows(ServerException.class, () -> Setup.recognize(installer)).reason());
	}

	@Test
	void knowsWhoMakesAServer() {
		assertEquals("PaperMC", Setup.maker("Paper").publisher());
		assertEquals("LGPL-2.1", Setup.maker("NeoForge").license());
		assertEquals("IzzelAliz", Setup.maker("Arclight").publisher());
		assertNull(Setup.maker("Inconnu"));
	}

	@Test
	void knowsWhoCanJoin() {
		assertTrue(Setup.canJoin("1.21", "1.21.1"));
		assertTrue(Setup.canJoin("26.4.1", "26.4.1"));
		assertFalse(Setup.canJoin("26.4", "26.4.1"));
		assertFalse(Setup.canJoin("1.21.1", "1.21.11"));
	}

	@Test
	void pluginServersRefuseSomeFolders() {
		assertTrue(Setup.refuses(root.resolve("ATM10+"), ServerKind.PLUGINS));
		assertTrue(Setup.refuses(root.resolve("a!"), ServerKind.HYBRID));
		assertFalse(Setup.refuses(root.resolve("ATM10+"), ServerKind.MODS));
	}

	@Test
	void presentsWhatIsDownloaded() {
		assertEquals(List.of("Paper", "LuckPerms"), Setup.programs(PAPER, ServerKind.PLUGINS, "Paper", true, false, Set.of()).stream().map(Program::name).toList());
		assertEquals(List.of("Fabric", "LuckPerms", "Fabric API"), Setup.programs(FABRIC, ServerKind.MODS, "Fabric", true, false, Set.of()).stream().map(Program::name).toList());
		assertEquals(List.of(), Setup.programs(null, ServerKind.HYBRID, "Arclight", false, false, Set.of()));
	}
}
