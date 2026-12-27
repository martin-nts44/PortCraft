package portcraft.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import portcraft.server.Launch;
import portcraft.server.SavedServer;
import portcraft.server.ServerKind;

class ModSheetMakerTest {
	private static final String BLOCK = "minecraft:block";

	@TempDir
	Path game;
	private final List<LoadedMod> mods = new ArrayList<>();
	private final Map<String, Map<String, Names>> registries = new HashMap<>();
	private final List<Channel> channels = new ArrayList<>();
	private final List<Extension> enums = new ArrayList<>();
	private final Set<String> flags = new HashSet<>();

	@BeforeEach
	void prepare() throws IOException {
		Files.createDirectories(game.resolve("mods"));
		mods.add(new LoadedMod("minecraft", "Minecraft", "1.21.1", null, "", Set.of(), Set.of(), false, List.of()));
		mods.add(new LoadedMod("neoforge", "NeoForge", "21.1.255", null, "", Set.of(), Set.of("minecraft"), false, List.of()));
		add("portcraft", "1.3.0");
		registries.put(BLOCK, new HashMap<>(Map.of("minecraft", Names.of(Set.of("stone")))));
	}

	private Path jar(Path folder, String name, Map<String, String> files) throws IOException {
		Path jar = Files.createDirectories(folder).resolve(name);
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
			for (Map.Entry<String, String> file : files.entrySet()) {
				zip.putNextEntry(new ZipEntry(file.getKey()));
				zip.write(file.getValue().getBytes());
			}
		}
		return jar;
	}

	private LoadedMod add(String id, String version, String... needs) throws IOException {
		return add(new LoadedMod(id, id.toUpperCase(), version, jar(game.resolve("mods"), id + ".jar", Map.of("a", id)), "", Set.of(), Set.of(needs), false, List.of()));
	}

	private LoadedMod nested(String id, String inside, String... needs) {
		return add(new LoadedMod(id, id, "1", null, inside, Set.of(), Set.of(needs), false, List.of()));
	}

	private LoadedMod add(LoadedMod mod) {
		mods.add(mod);
		return mod;
	}

	private void content(String namespace, String... names) {
		registries.get(BLOCK).put(namespace, Names.of(List.of(names)));
	}

	private RunningGame running(String loader) {
		return new RunningGame("1.21.1", 767, loader, "21.1.255", mods, new GameContent(registries, Set.of(), channels, enums, flags, Set.of(), Names.digest(1, List.of("a")), true));
	}

	private SheetMaker maker(String loader) {
		return new SheetMaker("Alex", running(loader), HashCache.open(game.resolve("portcraft/empreintes.json")), List.of(ModOrigins.read(game)));
	}

	private ModSheet world(String loader) throws IOException {
		return maker(loader).world(List.of(768));
	}

	private static List<String> ids(ModSheet sheet) {
		return sheet.mods().stream().map(mod -> mod.id() + (mod.advised() ? "?" : "")).toList();
	}

	@Test
	void tellsOnlyWhatMatters() throws IOException {
		add("sodium", "1");
		add("lootr", "1", "fabric-api", "minecraft", "absent");
		add("fabric-api", "1");
		nested("fabric-registry-sync-v0", "fabric-api");
		content("lootr", "lootr_chest");
		ModSheet sheet = world("fabric");
		assertEquals(List.of("fabric-api", "lootr"), ids(sheet));
		SheetMod lootr = sheet.mod("lootr");
		assertEquals("LOOTR", lootr.name());
		assertEquals("lootr.jar", lootr.file());
		assertEquals(Files.size(game.resolve("mods/lootr.jar")), lootr.size());
		assertEquals(128, lootr.sha512().length());
		assertEquals(List.of("fabric-api"), lootr.needs());
		assertEquals(Map.of("lootr", "lootr"), sheet.owners());
		assertEquals("Alex", sheet.host());
		// Rien ne traduit le contenu des mods vers une autre version du jeu.
		assertEquals(List.of(), sheet.otherProtocols());
		assertEquals(sheet.mods(), ModSheet.read(sheet.write()).mods());
	}

	/** Une variante de Fabric API qui en porte aussi le nom ne doit compter qu'une fois. */
	@Test
	void countsARenamedFabricApiOnce() throws IOException {
		LoadedMod fork = add("fork", "1");
		mods.remove(fork);
		add(new LoadedMod("fork", "Fork", "1", fork.file(), "", Set.of("fabric-api"), Set.of(), false, List.of()));
		content("fork", "a");
		assertEquals(List.of("fork"), ids(ModSheet.read(world("fabric").write())));
	}

	@Test
	void hasNothingToSayOfAPlainGame() throws IOException {
		add("sodium", "1");
		add("fabric-api", "1");
		ModSheet sheet = world("fabric");
		assertEquals(List.of(), sheet.mods());
		assertEquals(List.of(768), sheet.otherProtocols());
		assertTrue(sheet.known());
	}

	@Test
	void climbsToTheFileToInstall() throws IOException {
		add("big", "1");
		nested("inner", "big", "lib");
		add("lib", "2", "deeper");
		nested("deeper", "other");
		add("other", "1");
		content("inner", "a");
		// « deeper » est livrée dans un mod sans rapport : celui-ci n'est pas à installer pour autant.
		assertEquals(List.of("big", "lib"), ids(world("fabric")));
	}

	@Test
	void findsAnOwnerByItsFiles() throws IOException {
		Path root = Files.createDirectories(game.resolve("cloth"));
		Files.createDirectories(root.resolve("assets/cloth-config2/lang"));
		Path other = Files.createDirectories(game.resolve("other"));
		Files.createDirectories(other.resolve("data/cloth-config2/recipes"));
		add(new LoadedMod("aaa", "Autre", "1", null, "", Set.of(), Set.of(), false, List.of(other)));
		LoadedMod cloth = add("cloth-config", "15");
		mods.remove(cloth);
		add(new LoadedMod(cloth.id(), cloth.name(), cloth.version(), cloth.file(), "", Set.of(), Set.of(), false, List.of(root)));
		content("cloth-config2", "a");
		content("nobody", "b");
		ModSheet sheet = world("fabric");
		assertEquals(Map.of("cloth-config2", "cloth-config"), sheet.owners());
		assertEquals(List.of("cloth-config"), ids(sheet));
	}

	@Test
	void speaksOnceForSeveralModsInOneFile() throws IOException {
		LoadedMod first = add("first", "1");
		add(new LoadedMod("second", "Second", "1", first.file(), "", Set.of(), Set.of(), false, List.of()));
		content("second", "a");
		assertEquals(List.of("first"), ids(world("neoforge")));
	}

	@Test
	void advisesModsThatFriendsCanTalkTo() throws IOException {
		add("carryon", "1", "lib");
		add("lib", "1");
		add("appleskin", "1");
		add(new LoadedMod("zoom", "Zoom", "1", null, "", Set.of(), Set.of(), true, List.of()));
		add("fabric-api", "1");
		channels.add(new Channel("carryon:key", "play", "", "serverbound", true));
		channels.add(new Channel("appleskin:food", "play", "", "clientbound", true));
		channels.add(new Channel("zoom:a", "play", "", "serverbound", true));
		channels.add(new Channel("fabric-api:a", "play", "", "serverbound", true));
		ModSheet sheet = world("fabric");
		assertEquals(List.of("carryon?", "lib?"), ids(sheet));
		assertTrue(sheet.content().channels().isEmpty());
	}

	@Test
	void neverSpeaksOfPortcraftNorOfTheHostsTools() throws IOException {
		add("viafabric", "1");
		add("viabackwards", "1");
		for (String id : List.of("viafabric", "viabackwards", "portcraft")) channels.add(new Channel(id + ":a", "play", "", "", true));
		content("viafabric", "a");
		assertEquals(List.of(), ids(world("fabric")));
	}

	@Test
	void namesTheOwnersOfWhatNeoForgeChecks() throws IOException {
		add("create", "6");
		add("create_more", "1");
		add("aether", "1");
		add("jade", "1");
		channels.add(new Channel("create:main", "play", "1", "", false));
		channels.add(new Channel("jade:a", "play", "1", "clientbound", true));
		channels.add(new Channel("neoforge:a", "play", "1", "", true));
		enums.add(new Extension("Rarity", "", List.of("CREATE_MORE_GOLD", "CREATE_BRASS", "UNKNOWN_X")));
		flags.add("aether:sky");
		ModSheet sheet = world("neoforge");
		assertEquals(List.of("aether", "create", "create_more", "jade"), ids(sheet));
		assertEquals("create_more", sheet.owner("CREATE_MORE_GOLD"));
		assertEquals("create", sheet.owner("CREATE_BRASS"));
		assertEquals("UNKNOWN_X", sheet.owner("UNKNOWN_X"));
		assertEquals(3, sheet.content().channels().size());
		// Forge compare aussi les canaux.
		assertEquals(sheet.mods(), world("forge").mods());
		assertEquals(3, world("forge").content().channels().size());
	}

	@Test
	void addsTheNumbersOfCurseForge() throws IOException {
		LoadedMod lootr = add("lootr", "1");
		content("lootr", "a");
		Files.writeString(game.resolve("minecraftinstance.json"), "{\"installedAddons\":[{\"addonID\":361276,\"fileNameOnDisk\":\"lootr.jar\",\"installedFile\":{\"id\":5,\"fileLength\":"
				+ Files.size(lootr.file()) + "}}]}");
		assertEquals(new Origin(361276, 5, ""), world("fabric").mod("lootr").origin());
	}

	@Test
	void survivesAFileThatIsGone() throws IOException {
		LoadedMod lootr = add("lootr", "1");
		content("lootr", "a");
		Files.delete(lootr.file());
		SheetMod mod = world("fabric").mod("lootr");
		assertEquals("", mod.sha512());
		assertEquals("1", mod.version());
	}

	// ---- L'ami ----

	@Test
	void readsTheFriendsMods() throws IOException {
		LoadedMod create = add("create", "6");
		nested("inner", "create");
		add(new LoadedMod("fork", "Fork", "1", null, "", Set.of("original"), Set.of(), false, List.of()));
		channels.add(new Channel("inner:a", "play", "1", "", false));
		enums.add(new Extension("Rarity", "", List.of("CREATE_A")));
		String neoforge = "modLoader=\"javafml\"\n[[mods]]\nmodId=\"lootr\"\nversion=\"2\"\ndisplayName=\"Lootr\"\n";
		Path aside = jar(game.resolve("mods"), "lootr.jar.disabled", Map.of("META-INF/neoforge.mods.toml", neoforge));
		jar(game.resolve("mods"), "autre.jar.disabled", Map.of("fabric.mod.json", "{\"id\":\"autre\",\"version\":\"1\"}"));
		LocalMods mine = LocalMods.of(running("neoforge"), game.resolve("mods"));
		assertEquals(create.file(), mine.loaded("create").file());
		assertEquals("fork", mine.loaded("original").id());
		assertNull(mine.loaded("lootr"));
		assertEquals(new LocalMod("lootr", "Lootr", "2", aside, false), mine.aside("lootr", "9"));
		assertNull(mine.aside("autre", "1"));
		assertNull(LocalMods.of(running("forge"), game.resolve("mods")).aside("lootr", "2"), "fait pour NeoForge");
		assertEquals(Map.of("inner", "create", "CREATE_A", "create"), mine.owners());
	}

	@Test
	void agreesWithItself() throws IOException {
		add("lootr", "1");
		content("lootr", "a");
		channels.add(new Channel("lootr:a", "play", "1", "", false));
		for (String loader : List.of("fabric", "neoforge", "forge")) {
			assertEquals(List.of(), ModCheck.compare(ModSheet.read(world(loader).write()), LocalMods.of(running(loader), game.resolve("mods"))));
		}
	}

	// ---- Serveur séparé ----

	private SavedServer server(ServerKind kind, String brand, String version) {
		return new SavedServer("1", "Serveur", game.resolve("serveur"), new Launch(List.of("server.jar"), List.of()), kind, brand, version, 1024, true);
	}

	private void installed(String id, String version, String... files) throws IOException {
		Map<String, String> all = new HashMap<>(Map.of("fabric.mod.json", "{\"id\":\"" + id + "\",\"name\":\"" + id + "\",\"version\":\"" + version + "\"}"));
		for (String file : files) all.put(file, "x");
		jar(game.resolve("serveur/mods"), id + "-serveur.jar", all);
	}

	@Test
	void asksForNoModOnAPluginServer() throws IOException {
		add("lootr", "1");
		content("lootr", "a");
		ModSheet sheet = maker("fabric").server(server(ServerKind.PLUGINS, "Paper", "1.21.4"), 769, List.of(767));
		assertEquals(ModSheet.Kind.PLUGINS, sheet.kind());
		assertEquals("", sheet.loader());
		assertEquals("1.21.4", sheet.gameVersion());
		assertTrue(sheet.accepts(767));
		assertEquals(List.of(), sheet.mods());
		assertTrue(sheet.content().complete());
		assertEquals(ModSheet.Kind.SERVER, maker("fabric").server(server(ServerKind.VANILLA, "Minecraft", null), 767, List.of()).kind());
	}

	@Test
	void crossesThisGameWithTheModsOfTheServer() throws IOException {
		add("lootr", "1");
		add("create", "6");
		add("only-here", "1");
		add("sodium", "1");
		for (String id : List.of("lootr", "create", "only-here")) content(id, "a", "b");
		installed("lootr", "1");
		installed("create", "5");
		installed("lithium", "1");
		installed("sodium", "1");
		ModSheet sheet = maker("fabric").server(server(ServerKind.MODS, "Fabric", "1.21.1"), 767, List.of(768));
		assertEquals(List.of("create", "lootr"), ids(sheet));
		// Le fichier à avoir est celui du serveur, pas celui de l'hôte.
		assertEquals("create-serveur.jar", sheet.mod("create").file());
		assertEquals("5", sheet.mod("create").version());
		assertEquals(Names.of(Set.of("a", "b")), sheet.content().names(BLOCK, "lootr"));
		assertEquals(Names.SOME, sheet.content().names(BLOCK, "create"));
		assertEquals(List.of(), sheet.otherProtocols());
		assertFalse(sheet.content().complete(), "« lithium » n'est pas dans ce jeu");
		assertEquals(sheet.content().registries(), ModSheet.read(sheet.write()).content().registries());
	}

	@Test
	void onlyAdvisesWhatItGuesses() throws IOException {
		installed("lootr", "1", "assets/lootr/blockstates/chest.json");
		installed("lithium", "1");
		for (SavedServer server : List.of(server(ServerKind.MODS, "Fabric", "1.21.1"), server(ServerKind.MODS, "Fabric", "1.21.4"), server(ServerKind.HYBRID, "Banner", "1.21.4"))) {
			ModSheet sheet = maker("fabric").server(server, 767, List.of());
			assertEquals(List.of("lootr?"), ids(sheet));
			assertEquals("fabric", sheet.loader());
			assertFalse(sheet.content().complete());
			assertFalse(sheet.content().adds());
		}
	}
}
