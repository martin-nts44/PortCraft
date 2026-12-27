package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import portcraft.server.Modrinth.Installed;
import portcraft.server.Modrinth.Project;
import portcraft.server.Modrinth.Results;
import portcraft.server.ServerException.Reason;

@ResourceLock("modrinth")
class ModrinthTest {
	private static final List<String> PAPER = List.of("bukkit", "paper", "spigot");

	@TempDir
	Path directory;
	private Site site;

	@BeforeEach
	void open() throws IOException {
		site = new Site();
	}

	@AfterEach
	void close() {
		site.close();
	}

	@Test
	void asksForWhatTheServerCanLoad() throws Exception {
		Modrinth.search("home & away=1", server(ServerKind.PLUGINS, "Paper", "26.4.1"), 20, 500);
		assertEquals("/v2/search?query=home & away=1&facets=[[\"project_type:plugin\"],"
				+ "[\"categories:paper\",\"categories:spigot\",\"categories:bukkit\"],[\"versions:26.4.1\",\"versions:26.4\"]]"
				+ "&index=relevance&offset=20&limit=100", site.last());
		assertTrue(site.lastRaw().contains("query=home%20%26%20away%3D1&facets=%5B%5B%22"), site.lastRaw());

		Modrinth.search("", server(ServerKind.MODS, "NeoForge", "1.21.1"), -5, 0);
		assertEquals("/v2/search?query=&facets=[[\"project_type:mod\"],[\"categories:neoforge\"],[\"versions:1.21.1\"],"
				+ "[\"server_side:required\",\"server_side:optional\",\"server_side:unknown\"]]&index=downloads&offset=0&limit=1", site.last());

		Modrinth.search("", ServerKind.HYBRID, "1.21.11", 0, 20);
		assertTrue(site.last().contains("project_type:plugin"));
		// Arclight n'offre pas l'interface de Paper en 1.21.
		Modrinth.search("", server(ServerKind.HYBRID, "Arclight", "1.21.1"), 0, 20);
		assertFalse(site.last().contains("categories:paper"));
	}

	@Test
	void refusesServersThatLoadNothing() {
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.search("a", ServerKind.VANILLA, "1.21.1", 0, 20)));
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.suggestions(ServerKind.VANILLA, "1.21.1")));
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.install("a", ServerKind.VANILLA, "1.21.1", directory, new Progress())));
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.search("a", ServerKind.MODS, "1.21.1", 0, 20)), "chargeur inconnu");
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.search("a", ServerKind.PLUGINS, null, 0, 20)), "version inconnue");
		assertTrue(site.requests.isEmpty());
	}

	@Test
	void cleansWhatItShows() throws Exception {
		site.search = """
				{"hits":[{"project_id":"kbERwJ64","slug":"homeplugin","title":"§cHome\\u202ePlugin\\n","author":"a§","description":"%s",
				"license":"Apache-2.0","downloads":31155},
				{"project_id":"abcdefgh","slug":"../../evil?x=\\"","title":"","downloads":-4},{"project_id":"../x","slug":"x","title":"x"},7],
				"total_hits":251}""".formatted("long ".repeat(200));
		Results results = Modrinth.search("home", ServerKind.PLUGINS, "1.21.11", 0, 20);
		assertEquals(251, results.total());
		assertEquals(2, results.projects().size(), "un identifiant piégé est ignoré");
		Project first = results.projects().getFirst();
		assertEquals("HomePlugin", first.title());
		assertEquals("a", first.author());
		assertEquals(300, first.description().length());
		assertEquals(31155, first.downloads());
		assertEquals("https://modrinth.com/project/homeplugin", first.page());
		Project second = results.projects().get(1);
		assertEquals("https://modrinth.com/project/abcdefgh", second.page());
		assertEquals("abcdefgh", second.title());
		assertEquals(0, second.downloads());
	}

	@Test
	void explainsBadAnswers() {
		for (String answer : List.of("", "null", "[]", "{}", "{\"hits\":")) {
			site.search = answer;
			assertEquals(Reason.NETWORK, reason(() -> Modrinth.search("a", ServerKind.PLUGINS, "1.21.1", 0, 20)), answer);
		}
		site.status = 429;
		ServerException busy = assertThrows(ServerException.class, () -> Modrinth.search("a", ServerKind.PLUGINS, "1.21.1", 0, 20));
		assertEquals(Reason.NETWORK, busy.reason());
		assertTrue(busy.getMessage().contains("42 secondes"), busy.getMessage());
		assertEquals(6, site.requests.size(), "aucune nouvelle demande après un refus");
	}

	@Test
	void prefersTheLatestFinishedVersion() throws Exception {
		site.publish("AAAAAAAA", "old.jar", plugin("Home", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.11"));
		site.publish("AAAAAAAA", "good.jar", plugin("Home", "2"), "release", "2026-03-01T00:00:00Z", PAPER, List.of("1.21.10", "1.21.11"));
		site.publish("AAAAAAAA", "beta.jar", plugin("Home", "3"), "beta", "2026-05-01T00:00:00Z", PAPER, List.of("1.21.11"));
		site.publish("AAAAAAAA", "other-game.jar", plugin("Home", "4"), "release", "2026-06-01T00:00:00Z", PAPER, List.of("26.1"));
		site.publish("AAAAAAAA", "mod.jar", plugin("Home", "5"), "release", "2026-07-01T00:00:00Z", List.of("fabric"), List.of("1.21.11"));
		Path plugins = directory.resolve("plugins");
		assertEquals(List.of(plugins.resolve("good.jar")), Modrinth.install("AAAAAAAA", ServerKind.PLUGINS, "1.21.11", plugins, new Progress()));
		assertEquals(List.of("good.jar"), names(plugins));

		site.publish("BBBBBBBB", "alpha.jar", plugin("Sit", "2"), "alpha", "2026-05-01T00:00:00Z", PAPER, List.of("1.21.11"));
		site.publish("BBBBBBBB", "test.jar", plugin("Sit", "1"), "beta", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.11"));
		Installed trial = Modrinth.install("BBBBBBBB", paper("1.21.11"), new Progress());
		assertEquals(List.of(plugins.resolve("test.jar")), trial.files());
		assertFalse(trial.stable());
		assertTrue(trial.declared());
	}

	@Test
	void acceptsOnlyThePreviousVersionOfTheSameSeries() throws Exception {
		assertEquals("26.4", Modrinth.previous("26.4.1"));
		assertEquals("1.21.10", Modrinth.previous("1.21.11"));
		assertEquals("1.21", Modrinth.previous("1.21.1"));
		assertNull(Modrinth.previous("26.4"));
		assertNull(Modrinth.previous("1.21"));

		site.publish("AAAAAAAA", "home.jar", plugin("Home", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("26.3", "26.4"));
		Installed installed = Modrinth.install("AAAAAAAA", paper("26.4.1"), new Progress());
		assertFalse(installed.declared());
		assertTrue(installed.stable());
		assertEquals(List.of("home.jar"), names(directory.resolve("plugins")));

		site.publish("BBBBBBBB", "sit.jar", plugin("Sit", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("26.3"));
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.install("BBBBBBBB", paper("26.4.1"), new Progress())));
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.install("BBBBBBBB", paper("26.4"), new Progress())));
	}

	@Test
	void followsWhatIsRequiredWithoutLooping() throws Exception {
		site.publish("AAAAAAAA", "a.jar", plugin("A", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"), "BBBBBBBB", "CCCCCCCC", "GONE0000");
		site.publish("BBBBBBBB", "b.jar", plugin("B", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"), "AAAAAAAA", "CCCCCCCC");
		JsonObject c = site.publish("CCCCCCCC", "c.jar", plugin("C", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"), "BBBBBBBB");
		dependency(c, "optional").addProperty("project_id", "DDDDDDDD");
		dependency(c, "required").addProperty("file_name", "Autre-1.0.jar");
		dependency(c, "required").addProperty("version_id", "vvvvvvvv");
		site.pages.put("/v2/version/vvvvvvvv", "{\"project_id\":\"EEEEEEEE\"}");
		site.publish("EEEEEEEE", "e.jar", plugin("E", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"));
		Installed installed = Modrinth.install("AAAAAAAA", paper("1.21.1"), new Progress());
		assertEquals("a.jar", installed.files().getFirst().getFileName().toString());
		assertEquals(List.of("a.jar", "b.jar", "c.jar", "e.jar"), names(directory.resolve("plugins")));
		assertEquals(List.of("Autre-1.0.jar", "GONE0000"), installed.missing());
	}

	@Test
	void leavesDependenciesThePlayerAlreadyHas() throws Exception {
		Path plugins = Files.createDirectories(directory.resolve("plugins"));
		byte[] old = plugin("B", "1");
		site.publish("AAAAAAAA", "a.jar", plugin("A", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"), "BBBBBBBB", "CCCCCCCC");
		site.publish("BBBBBBBB", "b-1.jar", old, "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"));
		site.publish("BBBBBBBB", "b-2.jar", plugin("B", "2"), "release", "2026-02-01T00:00:00Z", PAPER, List.of("1.21.1"));
		site.publish("CCCCCCCC", "c.jar", plugin("C", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"));
		Files.write(plugins.resolve("b.jar"), old);
		Files.write(plugins.resolve("c-maison.jar"), plugin("C", "maison"));
		assertEquals(List.of(plugins.resolve("a.jar")), Modrinth.install("AAAAAAAA", paper("1.21.1"), new Progress()).files());
		assertEquals(List.of("a.jar", "b.jar", "c-maison.jar"), names(plugins));
		assertEquals(List.of("plugins"), names(directory));
	}

	@Test
	void stopsAtAReasonableNumberOfDependencies() {
		for (int i = 0; i < 10; i++) {
			site.publish("PROJECT" + i, i + ".jar", plugin("P" + i, "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"), "PROJECT" + (i + 1));
		}
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.install("PROJECT0", paper("1.21.1"), new Progress())));
		assertEquals(List.of(), names(directory));
	}

	@Test
	void readsWhatThePluginItselfNeeds() throws Exception {
		site.publish("DKY9btbd", "guard.jar", jar("plugin.yml", "name: WorldGuard\ndepend: [WorldEdit, 'Vault'] # indispensables\nsoftdepend: [Dynmap]\n"),
				"release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"));
		site.publish("1u6JkXh5", "edit.jar", plugin("WorldEdit", "7"), "beta", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"));
		Installed installed = Modrinth.install("DKY9btbd", paper("1.21.1"), new Progress());
		assertEquals(List.of("edit.jar", "guard.jar"), names(directory.resolve("plugins")));
		assertEquals(List.of("Vault"), installed.missing());
		assertFalse(installed.stable());

		// Une copie de Vault est arrivée entre-temps, et un autre plugin peut tenir le rôle demandé.
		Files.write(directory.resolve("plugins/vault.jar"), jar("plugin.yml", "name: VaultUnlocked\nprovides:\n- Vault\n"));
		assertEquals(List.of(), Modrinth.install("DKY9btbd", paper("1.21.1"), new Progress()).missing());
	}

	@Test
	void readsPaperPlugins() throws Exception {
		Path file = Files.write(directory.resolve("p.jar"), jar("plugin.yml", "name: Old\ndepend: [Nothing]", "paper-plugin.yml", """
				name: "Modern"
				description: |
				  name: Fake
				dependencies:
				  bootstrap:
				    Early:
				      required: true
				  server:
				    WorldEdit:
				      load: BEFORE
				    LuckPerms: {}
				    Maybe:
				      load: BEFORE
				      required: false
				authors: [a,
				  b]
				provides: [Other]
				"""));
		JarInfo info = JarInfo.plugin(file);
		assertEquals("Modern", info.name());
		assertEquals(List.of("WorldEdit", "LuckPerms"), List.copyOf(info.depends()));
		assertTrue(info.names().contains("other"));
	}

	@Test
	void replacesTheOldVersionAndKeepsItInTheBin() throws Exception {
		Path plugins = Files.createDirectories(directory.resolve("plugins"));
		byte[] old = plugin("Home", "1");
		site.publish("AAAAAAAA", "home-1.jar", old, "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"));
		site.publish("AAAAAAAA", "home.jar", plugin("Renamed", "2"), "release", "2026-02-01T00:00:00Z", PAPER, List.of("1.21.1"));
		Files.write(plugins.resolve("my-home.jar"), old);
		Files.write(plugins.resolve("home.jar"), plugin("Unrelated", "1"));
		Files.write(plugins.resolve("renamed.jar.disabled"), plugin("RENAMED", "0"));
		Files.writeString(plugins.resolve("broken.jar"), "rien");

		Installed installed = Modrinth.install("AAAAAAAA", paper("1.21.1"), new Progress());
		assertEquals(List.of(plugins.resolve("home (2).jar")), installed.files(), "un autre plugin portait déjà ce nom");
		assertEquals(List.of("broken.jar", "home (2).jar", "home.jar"), names(plugins));
		assertEquals(List.of("my-home.jar", "renamed.jar.disabled"), names(directory.resolve("portcraft-corbeille")));
		assertEquals(List.of("plugins", "portcraft-corbeille"), names(directory));

		// Déjà à jour : rien n'est retéléchargé.
		site.requests.clear();
		assertEquals(installed.files(), Modrinth.install("AAAAAAAA", paper("1.21.1"), new Progress()).files());
		assertTrue(site.requests.stream().noneMatch(request -> request.startsWith("/data")));
	}

	@Test
	void leavesTheFolderAloneWhenSomethingFails() throws Exception {
		Path plugins = Files.createDirectories(directory.resolve("plugins"));
		Files.write(plugins.resolve("home-0.jar"), plugin("Home", "0"));
		site.publish("AAAAAAAA", "home.jar", plugin("Home", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"), "BBBBBBBB");
		JsonObject wrong = site.publish("BBBBBBBB", "b.jar", plugin("B", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"));
		file(wrong).getAsJsonObject("hashes").addProperty("sha512", "0".repeat(128));
		assertEquals(Reason.CHECKSUM_MISMATCH, reason(() -> Modrinth.install("AAAAAAAA", paper("1.21.1"), new Progress())));
		assertEquals(List.of("home-0.jar"), names(plugins));
		assertEquals(List.of("plugins"), names(directory));

		Progress cancelled = new Progress();
		cancelled.cancel();
		assertEquals(Reason.CANCELLED, reason(() -> Modrinth.install("AAAAAAAA", paper("1.21.1"), cancelled)));
		assertEquals(List.of("home-0.jar"), names(plugins));
	}

	@Test
	void putsEverythingBackWhenAFileIsLocked() throws Exception {
		Path plugins = Files.createDirectories(directory.resolve("plugins"));
		Path first = Files.write(plugins.resolve("a.jar"), plugin("A", "0"));
		try (Placement placement = new Placement(plugins)) {
			Files.write(placement.add("new.jar"), plugin("A", "1"));
			ServerException e = assertThrows(ServerException.class, () -> placement.commit(List.of(first, plugins.resolve("absent.jar"))));
			assertEquals(Reason.FILES, e.reason());
		}
		assertEquals(List.of("a.jar"), names(plugins));
		assertEquals(List.of(), names(directory.resolve("portcraft-corbeille")));
	}

	@Test
	void refusesHostileFiles() throws Exception {
		JsonObject version = site.publish("AAAAAAAA", "home.jar", plugin("Home", "1"), "release", "2026-01-01T00:00:00Z", PAPER, List.of("1.21.1"));
		JsonObject file = file(version);
		for (String name : List.of("../home.jar", "..\\home.jar", "a/b.jar", "C:home.jar", "home.jar:x.jar", "a\u0000.jar", "a\u202erar.jar", "home.exe",
				"home.jar.exe", ".jar", "", "nul.jar", "a".repeat(200) + ".jar")) {
			file.addProperty("filename", name);
			assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.install("AAAAAAAA", paper("1.21.1"), new Progress())), name);
		}
		file.addProperty("filename", "home.jar");
		String good = file.get("url").getAsString();
		for (String url : List.of("https://example.com/home.jar", "http://cdn.modrinth.com/home.jar", "file:///C:/home.jar", "", good.replace("127.0.0.1", "127.0.0.1@example.com"),
				Modrinth.storage + "a b.jar")) {
			file.addProperty("url", url);
			assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.install("AAAAAAAA", paper("1.21.1"), new Progress())), url);
		}
		file.addProperty("url", good);
		for (long size : new long[] {0, -1, 201L * 1024 * 1024}) {
			file.addProperty("size", size);
			assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.install("AAAAAAAA", paper("1.21.1"), new Progress())));
		}
		file.addProperty("size", 10);
		assertEquals(Reason.NETWORK, reason(() -> Modrinth.install("AAAAAAAA", paper("1.21.1"), new Progress())), "plus gros qu'annoncé");
		file.addProperty("size", 100_000);
		file.getAsJsonObject("hashes").remove("sha512");
		assertEquals(Reason.CHECKSUM_MISMATCH, reason(() -> Modrinth.install("AAAAAAAA", paper("1.21.1"), new Progress())));
		version.add("files", new JsonArray());
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.install("AAAAAAAA", paper("1.21.1"), new Progress())));
		assertEquals(List.of(), names(directory));
		assertTrue(site.requests.stream().filter(request -> request.startsWith("/data")).count() == 1, "les autres refus précèdent tout téléchargement");
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.install("../user", paper("1.21.1"), new Progress())));
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.install("inconnu", paper("1.21.1"), new Progress())));
	}

	@Test
	void addsFabricApiWhenAModNeedsIt() throws Exception {
		List<String> fabric = List.of("fabric");
		site.publish("AAAAAAAA", "mod.jar", jar("fabric.mod.json", "{\"id\":\"mymod\",\"depends\":{\"minecraft\":\"*\",\"fabric-networking-api-v1\":\"*\",\"lib\":\"*\"}}"),
				"release", "2026-01-01T00:00:00Z", fabric, List.of("1.21.1"));
		site.publish("P7dR8mSH", "fabric-api.jar", jar("fabric.mod.json", "{\"id\":\"fabric-api\",\"provides\":[\"fabric\"]}"), "release",
				"2026-01-01T00:00:00Z", fabric, List.of("1.21.1"));
		SavedServer server = server(ServerKind.MODS, "Fabric", "1.21.1");
		Installed installed = Modrinth.install("AAAAAAAA", server, new Progress());
		assertEquals(List.of("fabric-api.jar", "mod.jar"), names(server.mods()));
		assertEquals(List.of(), installed.missing());

		// Un mod dont il manque une partie empêcherait le serveur de démarrer.
		site.publish("BBBBBBBB", "b.jar", jar("fabric.mod.json", "{\"id\":\"b\"}"), "release", "2026-01-01T00:00:00Z", fabric, List.of("1.21.1"), "GONE0000");
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> Modrinth.install("BBBBBBBB", server, new Progress())));
		assertEquals(List.of("fabric-api.jar", "mod.jar"), names(server.mods()));
	}

	@Test
	void suggestsWhatExists() throws Exception {
		site.search = "{\"hits\":[{\"project_id\":\"J6U9o3JG\",\"slug\":\"huskhomes\",\"title\":\"HuskHomes\",\"author\":\"William278\"},"
				+ "{\"project_id\":\"Vebnzrzj\",\"slug\":\"luckperms\",\"title\":\"LuckPerms\",\"author\":\"lucko\"}],\"total_hits\":2}";
		List<Project> found = Modrinth.suggestions(ServerKind.PLUGINS, "1.21.1");
		assertEquals(List.of("LuckPerms", "HuskHomes"), found.stream().map(Project::title).toList());
		assertEquals("lucko", found.getFirst().author());
		assertTrue(site.last().contains("[\"versions:1.21.1\"]"));
		assertTrue(site.last().contains("\"project_id:Vebnzrzj\",\"project_id:hXiIvTyT\""));
		assertFalse(site.last().contains("O4o4mKaq"), "GriefPrevention bannirait des amis");
		assertFalse(site.last().contains("TsLS8Py5"), "SkinsRestorer ne sert que sans vérification des comptes");
		assertEquals("Choisis ce que chaque joueur a le droit de faire.", Modrinth.phrase(found.getFirst()).french());
		assertNull(Modrinth.phrase(new Project("inconnu0", "", "", "", "", "", 0)));

		Files.writeString(directory.resolve("server.properties"), "online-mode=false\n");
		Modrinth.suggestions(paper("1.21.1"));
		assertTrue(site.last().contains("TsLS8Py5"));
		Modrinth.suggestions(server(ServerKind.MODS, "Fabric", "1.21.1"));
		assertTrue(site.last().contains("project_type:mod") && site.last().contains("fALzjamp") && !site.last().contains("P1OZGk5p"));
		assertTrue(site.last().contains("ghrZDhGW") && !site.last().contains("TsLS8Py5"), "le mod, et non le plugin du même genre");
	}

	@Test
	void suggestsOnlyOneToolToPrepareTheMap() throws Exception {
		String chunky = "{\"project_id\":\"fALzjamp\",\"slug\":\"chunky\",\"title\":\"Chunky\"}";
		String horizons = "{\"project_id\":\"uCdwusMi\",\"slug\":\"distanthorizons\",\"title\":\"Distant Horizons\"}";
		SavedServer server = server(ServerKind.MODS, "Fabric", "1.21.1");
		site.search = "{\"hits\":[" + chunky + "," + horizons + "],\"total_hits\":2}";
		assertEquals(List.of("Distant Horizons"), Modrinth.suggestions(server).stream().map(Project::title).toList());
		site.search = "{\"hits\":[" + chunky + "],\"total_hits\":1}";
		assertEquals(List.of("Chunky"), Modrinth.suggestions(server).stream().map(Project::title).toList());
	}

	@Test
	void suggestsWithoutTheNetwork() throws Exception {
		site.status = 500;
		assertEquals(List.of("LuckPerms", "HuskHomes", "Distant Horizons Support", "Chunky", "CoreProtect", "VeinMiner", "AxGraves", "GSit", "WorldEdit", "InvSee++", "ViaVersion",
				"ViaBackwards"), titles("1.21.1"));
		assertTrue(titles("1.21.11").contains("EssentialsX"));
		assertFalse(titles("1.21.11").contains("HuskHomes"), "EssentialsX fait déjà la même chose");
		assertFalse(titles("1.21.2").contains("InvSee++"));
		assertFalse(titles("26.4.1").contains("CoreProtect"));
		assertEquals(Reason.NETWORK, reason(() -> Modrinth.suggestions(ServerKind.PLUGINS, "27.1")), "rien n'est connu de cette version");
		assertEquals(Reason.NETWORK, reason(() -> Modrinth.suggestions(server(ServerKind.MODS, "Fabric", "1.21.1"))));
	}

	private static List<String> titles(String gameVersion) throws ServerException {
		return Modrinth.suggestions(ServerKind.PLUGINS, gameVersion).stream().map(Project::title).toList();
	}

	@Test
	void warnsAboutPluginsThatMistakeGuests() throws Exception {
		Path plugins = Files.createDirectories(directory.resolve("plugins/GriefPreventionData")).getParent();
		assertEquals(List.of(), Modrinth.unfairToGuests(plugins));
		assertEquals(List.of(), Modrinth.unfairToGuests(directory.resolve("absent")));
		Files.write(plugins.resolve("gp.jar"), plugin("GriefPrevention", "17"));
		assertEquals(List.of("GriefPrevention"), Modrinth.unfairToGuests(plugins));
		Path settings = plugins.resolve("GriefPreventionData/config.yml");
		Files.writeString(settings, "GriefPrevention:\n  SmartBan: true\n  MaxPlayersPerIpAddress: 0\n");
		assertEquals(List.of("GriefPrevention"), Modrinth.unfairToGuests(plugins));
		Files.writeString(settings, "GriefPrevention:\n  Claims:\n    Mode:\n      world: Survival\n  SmartBan: false\n  MaxPlayersPerIpAddress: 0\n");
		assertEquals(List.of(), Modrinth.unfairToGuests(plugins));
	}

	private SavedServer paper(String gameVersion) {
		return server(ServerKind.PLUGINS, "Paper", gameVersion);
	}

	private SavedServer server(ServerKind kind, String brand, String gameVersion) {
		return new SavedServer("id", "Serveur", directory, Launch.jar("server.jar"), kind, brand, gameVersion, 2048, true);
	}

	private interface Work {
		void run() throws ServerException;
	}

	private static Reason reason(Work work) {
		return assertThrows(ServerException.class, work::run).reason();
	}

	private static JsonObject file(JsonObject version) {
		return version.getAsJsonArray("files").get(0).getAsJsonObject();
	}

	private static JsonObject dependency(JsonObject version, String type) {
		JsonObject dependency = new JsonObject();
		dependency.addProperty("dependency_type", type);
		version.getAsJsonArray("dependencies").add(dependency);
		return dependency;
	}

	/** Les fichiers d'un dossier, par ordre alphabétique. */
	static List<String> names(Path folder) {
		if (!Files.exists(folder)) return List.of();
		try (Stream<Path> files = Files.list(folder)) {
			return files.map(file -> file.getFileName().toString()).sorted().toList();
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	static byte[] plugin(String name, String version) {
		return jar("plugin.yml", "name: " + name + "\nversion: '" + version + "'\nmain: a.B\n");
	}

	/** @param entries un nom, son contenu, un autre nom... */
	static byte[] jar(String... entries) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (int i = 0; i < entries.length; i += 2) {
				zip.putNextEntry(new ZipEntry(entries[i]));
				zip.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		return bytes.toByteArray();
	}

	static String sha512(byte[] content) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(content));
		} catch (NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
	}

	/** Un petit catalogue sur ce PC, que Portcraft prend pour le vrai jusqu'à sa fermeture. */
	static final class Site implements AutoCloseable {
		/** Ce qui a été demandé, dans l'ordre. */
		final List<String> requests = Collections.synchronizedList(new ArrayList<>());
		/** Les réponses toutes prêtes, par chemin. */
		final Map<String, String> pages = Collections.synchronizedMap(new HashMap<>());
		volatile String search = "{\"hits\":[],\"total_hits\":0}";
		volatile int status = 200;

		private final Map<String, JsonArray> versions = Collections.synchronizedMap(new HashMap<>());
		/** Ce que contient chaque fichier publié, par chemin. */
		final Map<String, byte[]> files = Collections.synchronizedMap(new HashMap<>());
		private final HttpServer server;
		private final String api = Modrinth.api;
		private final String storage = Modrinth.storage;

		Site() throws IOException {
			server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
			server.createContext("/", exchange -> {
				byte[] body = answer(exchange);
				exchange.getResponseHeaders().add("X-Ratelimit-Reset", "42");
				exchange.sendResponseHeaders(body == null ? 404 : status, body == null || body.length == 0 ? -1 : body.length);
				if (body != null && body.length > 0) exchange.getResponseBody().write(body);
				exchange.close();
			});
			server.start();
			String base = "http://127.0.0.1:" + server.getAddress().getPort();
			Modrinth.api = base + "/v2";
			Modrinth.storage = base + "/data/";
		}

		private byte[] answer(HttpExchange exchange) throws IOException {
			requests.add(exchange.getRequestURI().toString());
			String path = exchange.getRequestURI().getPath();
			if (status != 200) return new byte[0];
			if (path.startsWith("/data/")) return files.get(path);
			String text = pages.get(path);
			if (path.equals("/v2/search")) text = search;
			else if (path.equals("/v2/version_files")) text = identify(exchange);
			else if (path.endsWith("/version") && versions.containsKey(path.split("/")[3])) text = versions.get(path.split("/")[3]).toString();
			return text == null ? null : text.getBytes(StandardCharsets.UTF_8);
		}

		private String identify(HttpExchange exchange) throws IOException {
			JsonObject question = JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
			assertEquals("sha512", question.get("algorithm").getAsString());
			JsonObject answer = new JsonObject();
			for (JsonElement hash : question.getAsJsonArray("hashes")) {
				for (JsonArray project : List.copyOf(versions.values())) {
					for (JsonElement version : project) if (version.toString().contains(hash.getAsString())) answer.add(hash.getAsString(), version);
				}
			}
			return answer.toString();
		}

		/** Publie une version. Renvoie sa fiche, que l'essai peut encore changer. */
		JsonObject publish(String project, String name, byte[] content, String type, String date, List<String> loaders, List<String> gameVersions,
				String... required) {
			String path = "/data/" + project + "/" + files.size() + "/" + name;
			files.put(path, content);
			JsonObject version = JsonParser.parseString("""
					{"project_id":"%s","version_type":"%s","date_published":"%s","environment":"unknown","dependencies":[],"files":[
					{"filename":"extra.jar","primary":false},{"filename":"%s","primary":true,"size":%d,"hashes":{"sha512":"%s"},"url":"%s"}]}"""
					.formatted(project, type, date, name, content.length, sha512(content), Modrinth.storage + path.substring("/data/".length()))).getAsJsonObject();
			version.getAsJsonArray("files").add(version.getAsJsonArray("files").remove(0));
			version.add("loaders", array(loaders));
			version.add("game_versions", array(gameVersions));
			for (String need : required) dependency(version, "required").addProperty("project_id", need);
			versions.computeIfAbsent(project, key -> new JsonArray()).add(version);
			return version;
		}

		private static JsonArray array(List<String> texts) {
			JsonArray array = new JsonArray();
			texts.forEach(array::add);
			return array;
		}

		String lastRaw() {
			return requests.getLast();
		}

		String last() {
			return URLDecoder.decode(lastRaw(), StandardCharsets.UTF_8);
		}

		@Override
		public void close() {
			server.stop(0);
			Modrinth.api = api;
			Modrinth.storage = storage;
		}
	}
}
