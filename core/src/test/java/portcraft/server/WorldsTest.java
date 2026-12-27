package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import portcraft.core.Account;
import portcraft.core.Accounts;

import portcraft.core.Replace;
import portcraft.server.ServerException.Reason;

class WorldsTest {
	private static final UUID HOST = UUID.fromString("aed59fb0-518b-34d8-99d7-1328d1880c72");
	private static final UUID FRIEND = UUID.fromString("62814e94-54ac-3f60-b8cf-fb60343a6bb4");
	private static final FileTime OLD = FileTime.fromMillis(1_600_000_000_000L);
	private static final int V1_21_1 = 3955;
	private static final int V26_4_1 = 5141;
	private static final String BOOK = "{\"format\": 1, \"players\": {}}";

	@TempDir
	Path directory;
	private Path saves;

	@BeforeEach
	void prepare() throws IOException {
		saves = Files.createDirectory(directory.resolve("saves"));
	}

	// ---- Fabriquer des mondes ----

	private static Map<String, Object> map(Object... pairs) {
		Map<String, Object> map = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
		return map;
	}

	private static int[] id(UUID id) {
		return new int[] {(int) (id.getMostSignificantBits() >> 32), (int) id.getMostSignificantBits(), (int) (id.getLeastSignificantBits() >> 32),
				(int) id.getLeastSignificantBits()};
	}

	private static void write(Path file, String content) throws IOException {
		write(file, content.getBytes());
	}

	private static void write(Path file, byte[] content) throws IOException {
		Files.createDirectories(file.getParent());
		Files.write(file, content);
		Files.setLastModifiedTime(file, OLD);
	}

	private static void write(Path file, Map<String, Object> root) throws IOException {
		write(file, Nbt.of(root).bytes());
	}

	private static Map<String, Object> player(UUID id, int level) {
		return map("UUID", id(id), "XpLevel", level, "DataVersion", V1_21_1);
	}

	private static Map<String, Object> dimensions(String... more) {
		Map<String, Object> all = map("minecraft:overworld", map(), "minecraft:the_nether", map(), "minecraft:the_end", map());
		for (String one : more) all.put(one, map());
		return all;
	}

	/** Une survie de 1.21.1, telle que le jeu la range. */
	private Path oldSave(String name) throws IOException {
		Path save = saves.resolve(name);
		Map<String, Object> data = map("DataVersion", V1_21_1, "Version", map("Name", "1.21.1", "Id", V1_21_1), "LevelName", name, "Difficulty", (byte) 3,
				"hardcore", (byte) 0, "GameType", 0, "allowCommands", (byte) 1, "WorldGenSettings",
				map("seed", -42L, "generate_features", (byte) 0, "dimensions", dimensions("terralith:sky/high")), "DragonFight", map("DragonKilled", (byte) 0),
				"Player", player(HOST, 30));
		write(save.resolve("level.dat"), map("Data", data));
		write(save.resolve("level.dat_old"), map("Data", data));
		write(save.resolve("session.lock"), "\u2603");
		write(save.resolve("portcraft.json"), BOOK);
		write(save.resolve("region/r.0.0.mca"), new byte[300_000]);
		write(save.resolve("region/vide.mca"), "");
		write(save.resolve("data/raids.dat"), "raids");
		write(save.resolve("DIM-1/region/r.0.0.mca"), "nether");
		write(save.resolve("DIM1/region/r.0.0.mca"), "end");
		write(save.resolve("dimensions/terralith/sky/high/region/r.0.0.mca"), "ciel");
		write(save.resolve("playerdata/" + HOST + ".dat"), player(HOST, 12));
		write(save.resolve("playerdata/" + FRIEND + ".dat"), player(FRIEND, 7));
		write(save.resolve("stats/" + HOST + ".json"), "{}");
		Files.createDirectories(save.resolve("datapacks"));
		return save;
	}

	/** Une survie de 26.4.1. */
	private Path recentSave(String name) throws IOException {
		Path save = saves.resolve(name);
		Map<String, Object> data = map("DataVersion", V26_4_1, "Version", map("Name", "26.4.1", "Id", V26_4_1), "LevelName", name, "difficulty_settings",
				map("difficulty", "hard", "hardcore", (byte) 1, "locked", (byte) 0), "GameType", 1, "singleplayer_uuid", id(HOST));
		write(save.resolve("level.dat"), map("Data", data));
		write(save.resolve("session.lock"), "\u2603");
		write(save.resolve("data/minecraft/world_gen_settings.dat"),
				map("data", map("seed", 99L, "generate_structures", (byte) 1, "dimensions", dimensions()), "DataVersion", V26_4_1));
		for (String shared : List.of("game_rules", "weather", "world_clocks", "scheduled_events", "wandering_trader", "scoreboard")) {
			write(save.resolve("data/minecraft/" + shared + ".dat"), shared + " du solo");
		}
		for (String dimension : List.of("overworld", "the_nether", "the_end")) {
			write(save.resolve("dimensions/minecraft/" + dimension + "/region/r.0.0.mca"), dimension);
			write(save.resolve("dimensions/minecraft/" + dimension + "/data/minecraft/raids.dat"), "raids");
		}
		write(save.resolve("dimensions/minecraft/the_end/data/minecraft/ender_dragon_fight.dat"), "dragon");
		write(save.resolve("players/data/" + HOST + ".dat"), player(HOST, 30));
		return save;
	}

	private SavedServer server(ServerKind kind, String version) throws IOException {
		return new SavedServer("id", "Mon serveur", Files.createDirectories(directory.resolve("serveur")), Launch.jar("server.jar"), kind, "Test", version, 2048,
				true);
	}

	/** Ce que Paper fait d'un monde solo au premier lancement, jusqu'à la 1.21.11. */
	private static void playOnOldPaper(Path server) throws IOException {
		Path world = server.resolve("world");
		Map<String, Object> data = data(world);
		data.put("LevelName", "world");
		data.put("Bukkit.Version", "Paper/1.21.1");
		for (String[] apart : new String[][] {{"world_nether", "DIM-1"}, {"world_the_end", "DIM1"}, {"world_terralith_sky/high", "dimensions/terralith/sky/high"}}) {
			Path place = server.resolve(apart[0]).resolve(apart[1]);
			assertTrue(Files.isDirectory(place), "Paper en ferait un neuf");
			assertFalse(Files.exists(world.resolve(apart[1])));
			Map<String, Object> copy = new LinkedHashMap<>(data);
			if (apart[1].equals("DIM1")) copy.put("DragonFight", map("DragonKilled", (byte) 1));
			write(server.resolve(apart[0]).resolve("level.dat"), map("Data", copy));
			write(server.resolve(apart[0]).resolve("session.lock"), "\u2603");
		}
		write(world.resolve("level.dat"), map("Data", data));
		write(world.resolve("session.lock"), "\u2603");
		write(world.resolve("uid.dat"), "0123456789abcdef");
	}

	/** Ce que Paper en fait depuis 26.1. */
	private static void playOnRecentPaper(Path server) throws IOException {
		Path world = server.resolve("world");
		Map<String, Object> data = data(world);
		data.put("LevelName", "world");
		write(world.resolve("level.dat"), map("Data", data));
		write(world.resolve("session.lock"), "\u2603");
		for (String dimension : List.of("overworld", "the_nether", "the_end")) {
			Path place = world.resolve("dimensions/minecraft/" + dimension + "/data");
			for (String shared : List.of("game_rules", "weather", "world_clocks")) write(place.resolve("minecraft/" + shared + ".dat"), shared + " de " + dimension);
			write(place.resolve("minecraft/world_gen_settings.dat"), Files.readAllBytes(world.resolve("data/minecraft/world_gen_settings.dat")));
			write(place.resolve("paper/metadata.dat"), "identifiant");
			write(place.resolve("paper/level_overrides.dat"), "réglages");
		}
		for (String shared : List.of("scheduled_events", "wandering_trader")) {
			write(world.resolve("dimensions/minecraft/overworld/data/minecraft/" + shared + ".dat"), shared + " de overworld");
		}
		for (String shared : List.of("game_rules", "weather", "world_gen_settings", "scheduled_events", "wandering_trader")) {
			Files.delete(world.resolve("data/minecraft/" + shared + ".dat"));
		}
		// Paper garde à la racine une horloge qui n'est pas celle du monde.
		write(world.resolve("data/minecraft/world_clocks.dat"), "horloge arrêtée");
	}

	// ---- Regarder le résultat ----

	private static Map<String, Object> data(Path world) throws IOException {
		return Nbt.map(Nbt.read(world.resolve("level.dat")).root(), "Data");
	}

	private static long level(Path player) throws IOException {
		return Nbt.number(Nbt.read(player).root(), "XpLevel", -1);
	}

	/** Chaque fichier avec son contenu et sa date, chaque dossier avec un « / ». */
	private static Map<String, String> content(Path folder) throws IOException {
		Map<String, String> all = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(folder)) {
			for (Path path : (Iterable<Path>) paths::iterator) {
				String name = folder.relativize(path).toString().replace('\\', '/');
				if (Files.isDirectory(path)) all.put(name + "/", "");
				else all.put(name, Arrays.hashCode(Files.readAllBytes(path)) + " " + Files.getLastModifiedTime(path));
			}
		}
		return all;
	}

	private static Reason refusal(Executable action) {
		return assertThrows(ServerException.class, action).reason();
	}

	private static String property(SavedServer server, String key) throws IOException {
		return ServerProperties.load(server.directory()).get(key);
	}

	// ---- Solo vers serveur ----

	@Test
	void oldSaveBecomesTheWorldOfAServer() throws IOException {
		Path save = oldSave("Ma survie");
		Map<String, String> before = content(save);
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		write(server.directory().resolve("server.properties"), "motd=Salut\ndifficulty=easy\npvp=false\n");
		assertFalse(Worlds.hasWorld(server));
		Progress progress = new Progress();
		Worlds.toServer(save, server, progress);

		assertEquals(before, content(save), "l'original a changé");
		assertEquals(100, progress.percent());
		assertTrue(Worlds.hasWorld(server));
		Path world = server.directory().resolve("world");
		Map<String, String> copy = content(world);
		assertEquals(before.get("region/r.0.0.mca"), copy.get("region/r.0.0.mca"));
		// Déjà rangé comme Paper le ferait à son premier lancement.
		Map<String, String> nether = content(server.directory().resolve("world_nether"));
		assertEquals(before.get("DIM-1/region/r.0.0.mca"), nether.get("DIM-1/region/r.0.0.mca"));
		assertEquals(before.get("data/raids.dat"), nether.get("data/raids.dat"));
		assertEquals(copy.get("level.dat"), nether.get("level.dat"));
		assertTrue(copy.containsKey("region/vide.mca") && copy.containsKey("datapacks/"));
		assertFalse(copy.containsKey("session.lock"));
		assertFalse(copy.containsKey("portcraft.json"));
		assertEquals(BOOK, Files.readString(server.directory().resolve("portcraft.json")));

		// L'hôte est tel que le solo le montrait, et son ancien fichier reste à côté.
		assertEquals(30, level(world.resolve("playerdata/" + HOST + ".dat")));
		assertEquals(12, level(world.resolve("playerdata/" + HOST + ".dat_old")));
		assertEquals(before.get("playerdata/" + FRIEND + ".dat"), copy.get("playerdata/" + FRIEND + ".dat"));
		assertNull(data(world).get("Player"));
		assertArrayEquals(Files.readAllBytes(world.resolve("level.dat")), Files.readAllBytes(world.resolve("level.dat_old")));
		assertEquals("Ma survie", data(world).get("LevelName"));

		assertEquals("hard", property(server, "difficulty"));
		assertEquals("survival", property(server, "gamemode"));
		assertEquals("false", property(server, "hardcore"));
		assertEquals("-42", property(server, "level-seed"));
		assertEquals("false", property(server, "generate-structures"));
		assertEquals("true", property(server, "enable-command-block"));
		assertEquals("Salut", property(server, "motd"));
		assertEquals("false", property(server, "pvp"));
		assertEquals(List.of("portcraft.json", "server.properties", "server.properties.avant-portcraft", "world", "world_nether", "world_terralith_sky", "world_the_end"),
				names(server.directory()));
	}

	private static List<String> names(Path folder) throws IOException {
		return Cargo.children(folder).stream().map(path -> path.getFileName().toString()).sorted().toList();
	}

	@Test
	void hostWithoutAFileGetsOne() throws IOException {
		Path save = oldSave("Monde");
		Files.delete(save.resolve("playerdata/" + HOST + ".dat"));
		Map<String, Object> level = map("Data", data(save));
		Nbt.map(Nbt.map(level, "Data"), "Player").remove("DataVersion");
		write(save.resolve("level.dat"), level);
		SavedServer server = server(ServerKind.MODS, "1.21.1");
		Worlds.toServer(save, server, new Progress());
		Path file = server.directory().resolve("world/playerdata/" + HOST + ".dat");
		assertEquals(30, level(file));
		assertEquals(V1_21_1, Nbt.number(Nbt.read(file).root(), "DataVersion", 0), "sans version, le jeu le convertirait de travers");
	}

	/** Vu sur une vraie sauvegarde : le jeu a planté en quittant, après avoir enregistré l'hôte mais avant level.dat. */
	@Test
	void theMostRecentHostWins() throws IOException {
		Path save = oldSave("Monde");
		Files.setLastModifiedTime(save.resolve("playerdata/" + HOST + ".dat"), FileTime.fromMillis(OLD.toMillis() + 2_500));
		SavedServer server = server(ServerKind.MODS, "1.21.1");
		Worlds.toServer(save, server, new Progress());
		assertEquals(12, level(server.directory().resolve("world/playerdata/" + HOST + ".dat")));
	}

	@Test
	void aWorldTakenFromAPluginServerByHandKeepsItsPlayers() throws IOException {
		Path save = oldSave("Monde");
		Map<String, Object> data = data(save);
		data.put("Bukkit.Version", "Paper/1.21.1");
		write(save.resolve("level.dat"), map("Data", data));
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		Worlds.toServer(save, server, new Progress());
		assertEquals(12, level(server.directory().resolve("world/playerdata/" + HOST + ".dat")));
	}

	@Test
	void recentSaveBecomesTheWorldOfAServer() throws IOException {
		Path save = recentSave("Neuf");
		SavedServer server = server(ServerKind.MODS, "26.4.1");
		write(server.directory().resolve("server.properties"), "level-name=survie\n");
		Worlds.toServer(save, server, new Progress());
		Map<String, String> expected = content(save);
		Map<String, String> copy = content(server.directory().resolve("survie"));
		for (String changed : List.of("level.dat", "level.dat_old", "session.lock")) {
			expected.remove(changed);
			copy.remove(changed);
		}
		assertEquals(expected, copy);
		assertEquals("hard", property(server, "difficulty"));
		assertEquals("creative", property(server, "gamemode"));
		assertEquals("true", property(server, "hardcore"));
		assertEquals("99", property(server, "level-seed"));
		assertEquals("true", property(server, "generate-structures"));
		assertNull(property(server, "enable-command-block"), "c'est une règle du monde depuis la 1.21.9");
	}

	@Test
	void damagedLevelIsReplacedByItsSpare() throws IOException {
		Path save = oldSave("Abîmé");
		write(save.resolve("level.dat"), new byte[100]);
		SavedServer server = server(ServerKind.VANILLA, "1.21.1");
		Worlds.toServer(save, server, new Progress());
		assertEquals(V1_21_1, Worlds.dataVersion(server.directory().resolve("world")));

		write(save.resolve("level.dat_old"), "rien");
		assertEquals(-1, Worlds.dataVersion(save));
	}

	@Test
	void neverTouchesAServerThatAlreadyHasAWorld() throws IOException {
		Path save = oldSave("Monde");
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		write(server.directory().resolve("world/level.dat"), "précieux");
		Map<String, String> before = content(server.directory());
		assertEquals(Reason.FILES, refusal(() -> Worlds.toServer(save, server, new Progress())));
		assertEquals(before, content(server.directory()));
	}

	@Test
	void aForgottenNetherWouldHideTheOneOfTheSave() throws IOException {
		Path save = oldSave("Monde");
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		for (String forgotten : List.of("world_nether", "world_the_end", "world_terralith_sky")) {
			Path region = server.directory().resolve(forgotten).resolve(forgotten.endsWith("sky") ? "high/region/r.0.0.mca" : "region/r.0.0.mca");
			write(region, "autre");
			assertEquals(Reason.FILES, refusal(() -> Worlds.toServer(save, server, new Progress())), forgotten);
			assertEquals(List.of(forgotten), names(server.directory()));
			// Un serveur à mods ne regarde pas ces dossiers.
			SavedServer mods = server(ServerKind.MODS, "1.21.1");
			Worlds.toServer(save, mods, new Progress());
			assertEquals("autre", Files.readString(region));
			Setup.discard(directory, server.directory());
			Files.createDirectory(server.directory());
		}
	}

	@Test
	void emptyFoldersAreNotAWorld() throws IOException {
		Path save = oldSave("Monde");
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		Files.createDirectories(server.directory().resolve("world"));
		Files.createDirectories(server.directory().resolve("world_nether"));
		assertFalse(Worlds.hasWorld(server));
		Worlds.toServer(save, server, new Progress());
		assertTrue(Files.exists(server.directory().resolve("world_nether/DIM-1/region/r.0.0.mca")));
	}

	@Test
	void refusesAWorldNameThatLeavesTheServer() throws IOException {
		Path save = oldSave("Monde");
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		for (String name : new String[] {"", ".", "..", "../saves/ailleurs", "a/../..", directory.resolve("ailleurs").toString().replace('\\', '/')}) {
			write(server.directory().resolve("server.properties"), "level-name=" + name + "\n");
			assertEquals(Reason.FILES, refusal(() -> Worlds.toServer(save, server, new Progress())), name);
			assertEquals(Reason.FILES, refusal(() -> Worlds.toSolo(server, saves, "x", new Progress())), name);
			assertEquals(Reason.FILES, refusal(() -> Worlds.backUp(server, new Progress())), name);
			assertEquals(List.of("server.properties"), names(server.directory()));
		}
		assertEquals(List.of("Monde"), names(saves));
	}

	@Test
	void refusesAWorldFromTheFuture() throws IOException {
		Path save = recentSave("Futur");
		SavedServer old = server(ServerKind.PLUGINS, "1.21.11");
		assertTrue(Worlds.isTooNew(save, old), "d'après les noms de version");
		assertEquals(Reason.WORLD_TOO_NEW, refusal(() -> Worlds.toServer(save, old, new Progress())));
		assertEquals(List.of(), names(old.directory()));

		// Le fichier du serveur a le dernier mot sur la version annoncée.
		SavedServer server = server(ServerKind.PLUGINS, "26.4.1");
		assertFalse(Worlds.isTooNew(save, server));
		try (OutputStream out = Files.newOutputStream(server.directory().resolve("server.jar")); ZipOutputStream zip = new ZipOutputStream(out)) {
			zip.putNextEntry(new ZipEntry("version.json"));
			zip.write("{\"id\": \"26.4\", \"world_version\": 5136}".getBytes());
		}
		assertEquals(5136, Worlds.dataVersion(server));
		assertEquals(Reason.WORLD_TOO_NEW, refusal(() -> Worlds.toServer(save, server, new Progress())));
		assertTrue(Worlds.isTooNew(save, server(ServerKind.PLUGINS, null)));
		Files.delete(server.directory().resolve("server.jar"));
		assertEquals(-1, Worlds.dataVersion(server));
		assertFalse(Worlds.isTooNew(save, server(ServerKind.PLUGINS, null)), "rien ne permet de le dire");
	}

	// ---- Serveur vers solo ----

	@Test
	void oldPaperWorldComesBackToSolo() throws IOException {
		Path save = oldSave("Ma survie");
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		Worlds.toServer(save, server, new Progress());
		playOnOldPaper(server.directory());
		Path world = server.directory().resolve("world");
		// Un vieux level.dat a pu garder l'hôte d'avant le serveur : c'est son fichier qui compte.
		Map<String, Object> data = data(world);
		data.put("Player", player(HOST, 1));
		write(world.resolve("level.dat"), map("Data", data));
		write(world.resolve("playerdata/" + HOST + ".dat"), player(HOST, 45));
		write(server.directory().resolve("world_creatif/level.dat"), map("Data", data));
		Map<String, String> before = content(server.directory());

		assertEquals(List.of("world_creatif"), Worlds.otherWorlds(server));
		Path back = Worlds.toSolo(server, saves, "Ma survie", new Progress());

		assertEquals(before, content(server.directory()), "le serveur a changé");
		assertEquals("Ma survie (serveur)", back.getFileName().toString());
		assertEquals("Ma survie (serveur)", data(back).get("LevelName"));
		assertNull(data(back).get("Player"));
		assertEquals(45, level(back.resolve("playerdata/" + HOST + ".dat")));
		assertEquals(1, Nbt.number(Nbt.map(data(back), "DragonFight"), "DragonKilled", 0), "le dragon vaincu reviendrait");
		Map<String, String> expected = content(save);
		Map<String, String> copy = content(back);
		for (String name : List.of("region/r.0.0.mca", "DIM-1/region/r.0.0.mca", "DIM1/region/r.0.0.mca", "dimensions/terralith/sky/high/region/r.0.0.mca",
				"playerdata/" + FRIEND + ".dat", "stats/" + HOST + ".json")) {
			assertEquals(expected.get(name), copy.get(name), name);
		}
		assertTrue(copy.containsKey("portcraft.json"));
		assertFalse(copy.containsKey("session.lock"));
	}

	@Test
	void hostWhoNeverJoinedTheServerKeepsHisInventory() throws IOException {
		Path save = oldSave("Monde");
		Files.delete(save.resolve("playerdata/" + HOST + ".dat"));
		SavedServer server = server(ServerKind.VANILLA, "1.21.1");
		Files.move(save, server.directory().resolve("world"));
		Path back = Worlds.toSolo(server, saves, "Retour", new Progress());
		assertEquals(30, level(back.resolve("playerdata/" + HOST + ".dat")));
		assertNull(data(back).get("Player"));
	}

	@Test
	void modServerUsesItsOwnNether() throws IOException {
		Path save = oldSave("Monde");
		SavedServer server = server(ServerKind.MODS, "1.21.1");
		Worlds.toServer(save, server, new Progress());
		write(server.directory().resolve("world_nether/DIM-1/region/r.0.0.mca"), "reste d'un ancien Paper");
		Path back = Worlds.toSolo(server, saves, "Retour", new Progress());
		assertEquals("nether", Files.readString(back.resolve("DIM-1/region/r.0.0.mca")));

		SavedServer plugins = server(ServerKind.PLUGINS, "1.21.1");
		Path other = Worlds.toSolo(plugins, saves, "Retour", new Progress());
		assertEquals("reste d'un ancien Paper", Files.readString(other.resolve("DIM-1/region/r.0.0.mca")));
	}

	@Test
	void recentPaperWorldComesBackToSolo() throws IOException {
		Path save = recentSave("Neuf");
		SavedServer server = server(ServerKind.PLUGINS, "26.4.1");
		Worlds.toServer(save, server, new Progress());
		playOnRecentPaper(server.directory());
		write(server.directory().resolve("world/dimensions/minecraft/lobby/region/r.0.0.mca"), "monde d'un plugin");
		assertEquals(List.of("lobby"), Worlds.otherWorlds(server));
		Path back = Worlds.toSolo(server, saves, "Retour", new Progress());

		assertEquals("game_rules de overworld", Files.readString(back.resolve("data/minecraft/game_rules.dat")));
		assertEquals("world_clocks de overworld", Files.readString(back.resolve("data/minecraft/world_clocks.dat")));
		assertEquals("scheduled_events de overworld", Files.readString(back.resolve("data/minecraft/scheduled_events.dat")));
		assertEquals("scoreboard du solo", Files.readString(back.resolve("data/minecraft/scoreboard.dat")));
		assertEquals(99L, Nbt.number(Nbt.map(Nbt.read(back.resolve("data/minecraft/world_gen_settings.dat")).root(), "data"), "seed", 0));
		assertEquals("dragon", Files.readString(back.resolve("dimensions/minecraft/the_end/data/minecraft/ender_dragon_fight.dat")));
		assertNull(data(back).get("singleplayer_uuid"), "un ami ouvrirait ce monde avec l'inventaire de l'hôte");
		assertEquals("Retour", data(back).get("LevelName"));
		assertFalse(Files.exists(back.resolve("dimensions/minecraft/lobby")));
		// Paper reprendrait ces copies au prochain passage, plutôt que ce que le solo aura changé.
		assertFalse(Files.exists(back.resolve("dimensions/minecraft/the_nether/data/minecraft/game_rules.dat")));
		assertFalse(Files.exists(back.resolve("dimensions/minecraft/overworld/data/paper/level_overrides.dat")));
		assertTrue(Files.exists(back.resolve("dimensions/minecraft/overworld/data/paper/metadata.dat")));
	}

	@Test
	void refusesToReturnAWorldWithoutItsSeed() throws IOException {
		Path save = recentSave("Neuf");
		SavedServer server = server(ServerKind.VANILLA, "26.4.1");
		Worlds.toServer(save, server, new Progress());
		Files.delete(server.directory().resolve("world/data/minecraft/world_gen_settings.dat"));
		assertEquals(Reason.FILES, refusal(() -> Worlds.toSolo(server, saves, "Retour", new Progress())));
		assertEquals(List.of("Neuf"), names(saves));
	}

	@Test
	void roundTripLosesNothing() throws IOException {
		for (boolean recent : new boolean[] {false, true}) {
			Path save = recent ? recentSave("Neuf") : oldSave("Vieux");
			SavedServer server = new SavedServer("id", "S", Files.createDirectories(directory.resolve("aller " + recent)), Launch.jar("server.jar"),
					ServerKind.PLUGINS, "Paper", recent ? "26.4.1" : "1.21.1", 2048, true);
			Worlds.toServer(save, server, new Progress());
			Path back = Worlds.toSolo(server, saves, "Retour", new Progress());
			Map<String, String> expected = content(save);
			Map<String, String> copy = content(back);
			// level.dat est réécrit, et l'hôte y passe de level.dat à son fichier.
			for (String changed : List.of("level.dat", "level.dat_old", "session.lock", "playerdata/" + HOST + ".dat", "playerdata/" + HOST + ".dat_old",
					"portcraft.json")) {
				expected.remove(changed);
				copy.remove(changed);
			}
			assertEquals(expected, copy);
			Map<String, Object> before = data(save);
			Map<String, Object> after = data(back);
			for (Map<String, Object> data : List.of(before, after)) List.of("Player", "singleplayer_uuid", "LevelName").forEach(data::remove);
			assertArrayEquals(Nbt.of(before).bytes(), Nbt.of(after).bytes());
			assertEquals(30, level(back.resolve((recent ? "players/data/" : "playerdata/") + HOST + ".dat")));
		}
	}

	// ---- Échecs ----

	@Test
	void refusesAnOpenWorld() throws IOException {
		Path save = oldSave("Ouvert");
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		try (FileChannel game = FileChannel.open(save.resolve("session.lock"), StandardOpenOption.WRITE)) {
			game.lock();
			assertEquals(Reason.WORLD_IN_USE, refusal(() -> Worlds.toServer(save, server, new Progress())));
			assertEquals(List.of(), names(server.directory()));
		}
		Worlds.toServer(save, server, new Progress());
		playOnOldPaper(server.directory());
		try (FileChannel paper = FileChannel.open(server.directory().resolve("world_nether/session.lock"), StandardOpenOption.WRITE)) {
			paper.lock();
			assertEquals(Reason.WORLD_IN_USE, refusal(() -> Worlds.toSolo(server, saves, "Retour", new Progress())));
			assertEquals(Reason.WORLD_IN_USE, refusal(() -> Worlds.backUp(server, new Progress())));
		}
		assertEquals(List.of("Ouvert"), names(saves));
		assertFalse(Files.exists(server.directory().resolve("sauvegardes")));
		Worlds.toSolo(server, saves, "Retour", new Progress());
	}

	/** Un fichier qui paraît énorme sans prendre de place. */
	private static void hollow(Path file, long size) throws IOException {
		Files.createDirectories(file.getParent());
		try (SeekableByteChannel out = Files.newByteChannel(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, StandardOpenOption.SPARSE)) {
			out.position(size - 1);
			out.write(ByteBuffer.wrap(new byte[1]));
		} catch (IOException e) {
			assumeTrue(false, "ce disque ne sait pas faire de fichier creux");
		}
	}

	@Test
	void cancellingLeavesNothingBehind() throws Exception {
		Path save = oldSave("Grand");
		hollow(save.resolve("region/r.9.9.mca"), 512L * 1024 * 1024);
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		write(server.directory().resolve("server.properties"), "difficulty=easy\n");
		Map<String, String> before = content(server.directory());
		cancelHalfway(progress -> Worlds.toServer(save, server, progress));
		assertEquals(before, content(server.directory()));

		Files.createDirectory(server.directory().resolve("world"));
		Files.move(save.resolve("region"), server.directory().resolve("world/region"));
		Files.move(save.resolve("level.dat"), server.directory().resolve("world/level.dat"));
		cancelHalfway(progress -> Worlds.toSolo(server, saves, "Retour", progress));
		assertEquals(List.of("Grand"), names(saves));
		cancelHalfway(progress -> Worlds.backUp(server, progress));
		assertEquals(List.of(), names(server.directory().resolve("sauvegardes")));
	}

	private interface Work {
		void run(Progress progress) throws ServerException;
	}

	private static void cancelHalfway(Work work) throws InterruptedException {
		Progress progress = new Progress();
		Thread player = Thread.ofPlatform().start(() -> {
			while (progress.percent() < 1) Thread.onSpinWait();
			progress.cancel();
		});
		assertEquals(Reason.CANCELLED, refusal(() -> work.run(progress)));
		player.join();
	}

	@Test
	void refusesToFillTheDisk() throws IOException {
		Path save = oldSave("Énorme");
		hollow(save.resolve("region/r.9.9.mca"), directory.toFile().getUsableSpace() + 1);
		SavedServer server = server(ServerKind.VANILLA, "1.21.1");
		assertEquals(Reason.DISK_FULL, refusal(() -> Worlds.toServer(save, server, new Progress())));
		assertEquals(List.of(), names(server.directory()));
		Files.move(save, server.directory().resolve("world"));
		assertEquals(Reason.DISK_FULL, refusal(() -> Worlds.toSolo(server, saves, "Retour", new Progress())));
		assertEquals(Reason.DISK_FULL, refusal(() -> Worlds.backUp(server, new Progress())));
		assertEquals(List.of(), names(saves));
		assertEquals(List.of(), names(server.directory().resolve("sauvegardes")));
	}

	@Test
	void neverFollowsALinkOutOfTheWorld() throws Exception {
		assumeTrue(System.getProperty("os.name").startsWith("Windows"));
		Path save = oldSave("Relié");
		Path outside = Files.createDirectory(directory.resolve("photos"));
		write(outside.resolve("vacances.jpg"), "précieux");
		Process link = new ProcessBuilder("cmd", "/c", "mklink", "/J", save.resolve("region/lien").toString(), outside.toString()).start();
		link.getInputStream().readAllBytes();
		assumeTrue(link.waitFor() == 0);
		SavedServer server = server(ServerKind.VANILLA, "1.21.1");
		assertEquals(Reason.WORLD_LINKED, refusal(() -> Worlds.toServer(save, server, new Progress())), "une copie incomplète passerait pour complète");
		assertEquals(List.of(), names(server.directory()));
		assertEquals("précieux", Files.readString(outside.resolve("vacances.jpg")));
		assertTrue(Worlds.size(save) > 0);
	}

	@Test
	void acceptsVeryLongPaths() throws IOException {
		Path save = oldSave("Long");
		String deep = "generated/" + ("dossier-au-nom-interminable/".repeat(10)) + "maison.nbt";
		write(save.resolve(deep), "maison");
		SavedServer server = server(ServerKind.VANILLA, "1.21.1");
		Worlds.toServer(save, server, new Progress());
		assertEquals("maison", Files.readString(Worlds.toSolo(server, saves, "Retour", new Progress()).resolve(deep)));
		assertTrue(Files.size(Worlds.backUp(server, new Progress())) > 0);
	}

	/** Un antivirus lit un fichier de la copie : sous Windows, son dossier ne peut alors ni changer de nom ni s'effacer. */
	private static Thread reader(Path saves, String file, long holdFor, List<Path> held) {
		return Thread.ofPlatform().start(() -> {
			try {
				for (long limit = System.nanoTime() + 5_000_000_000L; System.nanoTime() < limit; ) {
					for (Path work : Cargo.children(saves.resolve(".portcraft"))) {
						if (!Files.isRegularFile(work.resolve(file))) continue;
						try (RandomAccessFile open = new RandomAccessFile(work.resolve(file).toFile(), "r")) {
							held.add(work);
							Thread.sleep(holdFor);
						}
						return;
					}
				}
			} catch (IOException | InterruptedException e) {
				throw new IllegalStateException(e);
			}
		});
	}

	@Test
	void waitsForAFileThatAnAntivirusIsReading() throws Exception {
		SavedServer server = server(ServerKind.MODS, "1.21.1");
		Worlds.toServer(oldSave("Monde"), server, new Progress());
		List<Path> held = new ArrayList<>();
		Thread antivirus = reader(saves, "region/r.0.0.mca", 700, held);
		Path back = Worlds.toSolo(server, saves, "Retour", new Progress());
		antivirus.join();
		assertEquals(1, held.size());
		assertTrue(Files.exists(back.resolve("level.dat")));
		assertEquals(List.of("Monde", "Retour"), names(saves));
	}

	@Test
	void aStuckCopyIsNeverShownAsAWorldAndGoesAwayNextTime() throws Exception {
		assumeTrue(System.getProperty("os.name").startsWith("Windows"));
		SavedServer server = server(ServerKind.MODS, "1.21.1");
		Worlds.toServer(oldSave("Monde"), server, new Progress());
		// Comme si le jeu avait été tué au milieu d'une copie.
		Path left = saves.resolve(".portcraft/" + WorkFolder.START + "0badcafe");
		write(left.resolve("level.dat"), "à moitié fait");
		write(left.resolve("region/r.0.0.mca"), "à moitié fait");
		assertEquals(List.of(".portcraft", "Monde"), names(saves));
		assertFalse(Files.exists(saves.resolve(".portcraft/level.dat")) || Files.exists(saves.resolve(".portcraft/level.dat_old")), "le jeu le montrerait");
		Worlds.toSolo(server, saves, "Retour", new Progress());
		assertEquals(List.of("Monde", "Retour"), names(saves));

		// Celui-ci porte la marque d'un monde ouvert : personne n'a pu le faire, mais rien ne presse de l'effacer.
		write(left.resolve("session.lock"), "x");
		Worlds.toSolo(server, saves, "Retour", new Progress());
		assertTrue(Files.exists(left.resolve("session.lock")));
	}

	@Test
	void aWorldOpenedByThisGameKeepsItsLock() throws IOException {
		Path save = oldSave("Ouvert");
		int before = WorldLocks.leftOpen();
		try (FileChannel game = FileChannel.open(save.resolve("session.lock"), StandardOpenOption.WRITE)) {
			game.lock();
			for (int i = 0; i < 3; i++) {
				try (WorldLocks linux = new WorldLocks(true)) {
					assertEquals(Reason.WORLD_IN_USE, refusal(() -> linux.take(save)));
				}
				assertEquals(before + 1, WorldLocks.leftOpen(), "fermer ce fichier ferait perdre au jeu son verrou");
			}
		}
		try (WorldLocks linux = new WorldLocks(true)) {
			linux.take(save);
			assertEquals(before, WorldLocks.leftOpen());
			assertEquals(Reason.WORLD_IN_USE, refusal(() -> new WorldLocks(false).take(save)));
		}
		new WorldLocks(false).take(save.resolveSibling("absent"));
	}

	/** Attend que le dossier d'attente de ce serveur contienne ce fichier. */
	private static Path waiting(Path server, String file) throws Exception {
		for (long limit = System.nanoTime() + 10_000_000_000L; System.nanoTime() < limit; Thread.sleep(5)) {
			for (Path work : Cargo.children(server)) {
				if (work.getFileName().toString().startsWith(WorkFolder.START) && Files.exists(work.resolve(file))) return work.resolve(file);
			}
		}
		throw new AssertionError(file + " n'arrive pas");
	}

	private static boolean free(Path save) {
		try (WorldLocks game = new WorldLocks(false)) {
			game.take(save);
			return true;
		} catch (ServerException e) {
			return false;
		}
	}

	@Test
	void theSurvivalCanBeOpenedAgainAsSoonAsItIsRead() throws Exception {
		assumeTrue(System.getProperty("os.name").startsWith("Windows"));
		Path save = oldSave("Monde");
		SavedServer server = server(ServerKind.VANILLA, "1.21.1");
		Thread worker = Thread.ofPlatform().start(() -> assertDoesNotThrow(() -> Worlds.toServer(save, server, new Progress())));
		// Tenu par un antivirus : la copie, déjà faite, attend pour prendre sa place.
		try (RandomAccessFile held = new RandomAccessFile(waiting(server.directory(), "monde/region/r.0.0.mca").toFile(), "r")) {
			waiting(server.directory(), "monde/level.dat");
			assertTrue(free(save));
			Thread.sleep(50);
			assertTrue(worker.isAlive());
		}
		worker.join();
		assertTrue(Worlds.hasWorld(server));
	}

	@Test
	void aCancelledCopyFreesTheSurvivalBeforeCleaningUp() throws Exception {
		assumeTrue(System.getProperty("os.name").startsWith("Windows"));
		Path save = oldSave("Monde");
		hollow(save.resolve("region/r.9.9.mca"), 512L * 1024 * 1024);
		SavedServer server = server(ServerKind.VANILLA, "1.21.1");
		Progress progress = new Progress();
		List<Reason> result = new ArrayList<>();
		Thread worker = Thread.ofPlatform().start(() -> result.add(refusal(() -> Worlds.toServer(save, server, progress))));
		// Ce fichier retarde l'effacement, comme le ferait une grosse copie partielle.
		try (RandomAccessFile held = new RandomAccessFile(waiting(server.directory(), "monde/region/r.0.0.mca").toFile(), "r")) {
			progress.cancel();
			boolean freed = false;
			for (int i = 0; i < 100 && !freed; i++) {
				Thread.sleep(10);
				freed = free(save);
			}
			assertTrue(freed && worker.isAlive());
		}
		worker.join();
		assertEquals(List.of(Reason.CANCELLED), result);
		assertEquals(List.of(), names(server.directory()));
	}

	@Test
	void flushingChangesNothingAndCanBeCancelled() throws IOException {
		Path save = oldSave("Monde");
		Map<String, String> before = content(save);
		Progress progress = new Progress();
		Cargo.flush(save, progress);
		assertEquals(before, content(save));
		assertEquals(100, progress.percent());
		progress.cancel();
		assertEquals(Reason.CANCELLED, refusal(() -> Cargo.flush(save, progress)));
	}

	@Test
	void saysWhenTheDiskFilledUpOnTheWay() throws IOException {
		Path save = oldSave("Monde");
		Cargo cargo = new Cargo();
		cargo.add(save, "", path -> path, new Progress());
		IOException failure = new IOException("plus de place");
		// Rien n'était encore copié : la place n'y est pour rien.
		assertEquals(Reason.FILES, cargo.explain(failure, 0, new Progress()).reason());
		cargo.copy(directory.resolve("copie"), new Progress());
		assertEquals(Reason.DISK_FULL, cargo.explain(failure, 0, new Progress()).reason());
		assertEquals(Reason.DISK_FULL, cargo.explain(failure, 1024 * 1024, new Progress()).reason());
		assertEquals(Reason.FILES, cargo.explain(failure, 10L << 30, new Progress()).reason());
		assertEquals(Reason.FILES, cargo.explain(failure, -1, new Progress()).reason());
	}

	// ---- L'hôte et son compte ----

	private static final Worlds.Host STEVE = new Worlds.Host("Steve", HOST);

	private Path toSolo(SavedServer server, Worlds.Host host, int dataVersion, boolean unused) throws ServerException {
		return Worlds.toSolo(server, new Worlds.Solo(saves, List.of("Retour", "Retour (serveur)"), host, dataVersion, unused), new Progress());
	}

	@Test
	void hostComesBackFromAServerThatDoesNotCheckAccounts() throws IOException {
		for (boolean recent : new boolean[] {false, true}) {
			SavedServer server = server(ServerKind.PLUGINS, recent ? "26.4.1" : "1.21.1");
			write(server.directory().resolve("server.properties"), "online-mode=false\n");
			Worlds.toServer(recent ? recentSave("Neuf") : oldSave("Vieux"), server, STEVE, new Progress());
			String players = recent ? "players/" : "";
			Path file = server.directory().resolve("world/" + players + (recent ? "data/" : "playerdata/") + STEVE.offline() + ".dat");
			assertEquals(30, level(file), "il arriverait les mains vides");
			assertEquals(STEVE.offline(), Nbt.uuid(Nbt.read(file).root()), "le jeu prend l'identifiant dans le fichier");
			if (!recent) assertTrue(Files.exists(server.directory().resolve("world/stats/" + STEVE.offline() + ".json")));

			Files.write(file, Nbt.of(player(STEVE.offline(), 60)).bytes());
			write(server.directory().resolve("world/" + players + "stats/" + STEVE.offline() + ".json"), "{\"serveur\": 1}");
			write(server.directory().resolve("world/" + players + "advancements/" + STEVE.offline() + ".json"), "{\"nether\": 1}");
			Path back = toSolo(server, STEVE, -1, false);
			Path own = back.resolve(players + (recent ? "data/" : "playerdata/") + HOST + ".dat");
			assertEquals(60, level(own));
			assertEquals(HOST, Nbt.uuid(Nbt.read(own).root()));
			assertEquals(30, level(own.resolveSibling(HOST + ".dat_old")));
			assertEquals("{\"serveur\": 1}", Files.readString(back.resolve(players + "stats/" + HOST + ".json")));
			assertEquals("{\"nether\": 1}", Files.readString(back.resolve(players + "advancements/" + HOST + ".json")));
			assertEquals(7, recent ? 7 : level(back.resolve("playerdata/" + FRIEND + ".dat")));
			Setup.discard(directory, server.directory());
		}
	}

	@Test
	void friendsKeepTheirThingsOnTheServer() throws IOException {
		UUID real = UUID.fromString("44444444-5555-4666-8777-888888888888");
		for (boolean online : new boolean[] {true, false}) {
			SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
			write(server.directory().resolve("server.properties"), "online-mode=" + online + "\n");
			Path save = oldSave("Amis " + online);
			write(save.resolve(Accounts.FILE), "{\"format\": 1, \"players\": [{\"key\": \"k\", \"name\": \"Alex\", \"account\": \"" + FRIEND + "\", \"mojang\": \"" + real + "\"}]}");
			Worlds.toServer(save, server, STEVE, new Progress());
			UUID seen = online ? real : Account.invented("Alex");
			Path file = server.directory().resolve("world/playerdata/" + seen + ".dat");
			assertEquals(7, level(file), "il arriverait les mains vides");
			assertEquals(seen, Nbt.uuid(Nbt.read(file).root()));
			assertFalse(Files.exists(server.directory().resolve("world/" + Accounts.FILE)));
			Setup.discard(directory, server.directory());
		}
	}

	@Test
	void anOldLocalFileDoesNotReplaceTheRealOne() throws IOException {
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		Worlds.toServer(oldSave("Monde"), server, STEVE, new Progress());
		Path players = server.directory().resolve("world/playerdata");
		write(players.resolve(STEVE.offline() + ".dat"), player(STEVE.offline(), 1));
		Files.write(players.resolve(HOST + ".dat"), Nbt.of(player(HOST, 45)).bytes());
		assertEquals(45, level(toSolo(server, STEVE, -1, false).resolve("playerdata/" + HOST + ".dat")));
	}

	@Test
	void aWorldFromSomeoneElseGivesTheHostWhatSoloShowed() throws IOException {
		Path save = oldSave("Reçu");
		Map<String, Object> data = data(save);
		data.put("Player", player(FRIEND, 88));
		write(save.resolve("level.dat"), map("Data", data));
		Path own = save.resolve("playerdata/" + HOST + ".dat");
		// L'hôte est déjà venu dans ce monde : il retrouve ses affaires, pas celles de l'ami.
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		Worlds.toServer(save, server, STEVE, new Progress());
		assertEquals(12, level(server.directory().resolve("world/playerdata/" + HOST + ".dat")));
		assertEquals(88, level(server.directory().resolve("world/playerdata/" + FRIEND + ".dat")));
		Setup.discard(directory, server.directory());

		// Jamais venu, ou venu avec un autre compte : le solo lui montrait celles de level.dat.
		Files.delete(own);
		Files.delete(save.resolve("stats/" + HOST + ".json"));
		write(save.resolve("stats/" + FRIEND + ".json"), "{}");
		server = server(ServerKind.PLUGINS, "1.21.1");
		Worlds.toServer(save, server, STEVE, new Progress());
		Path file = server.directory().resolve("world/playerdata/" + HOST + ".dat");
		assertEquals(88, level(file));
		assertEquals(HOST, Nbt.uuid(Nbt.read(file).root()));
		assertEquals(88, level(server.directory().resolve("world/playerdata/" + FRIEND + ".dat")));
		assertFalse(Files.exists(server.directory().resolve("world/stats/" + HOST + ".json")), "le solo ne les donnerait pas non plus");
	}

	@Test
	void playersLeftInAPluginWorldWaitAtTheSpawnPoint() throws IOException {
		Path save = oldSave("Monde");
		Map<String, Object> data = data(save);
		data.putAll(map("SpawnX", 100, "SpawnY", 70, "SpawnZ", -3));
		write(save.resolve("level.dat"), map("Data", data));
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		Worlds.toServer(save, server, new Progress());
		Path players = server.directory().resolve("world/playerdata");
		Nbt.Listing far = new Nbt.Listing((byte) 6, List.of(5000.0, 12.0, 5000.0));
		Map<String, Object> lost = player(HOST, 45);
		lost.putAll(map("Dimension", "minecraft:world_lobby", "Pos", far, "RootVehicle", map("Entity", map("id", "minecraft:horse", "Pos", far)),
				"WorldUUIDMost", 1L, "WorldUUIDLeast", 2L));
		write(players.resolve(HOST + ".dat"), lost);
		Map<String, Object> fine = player(FRIEND, 7);
		fine.putAll(map("Dimension", "terralith:sky/high", "Pos", far, "WorldUUIDMost", 1L, "WorldUUIDLeast", 2L));
		write(players.resolve(FRIEND + ".dat"), fine);

		Path back = Worlds.toSolo(server, saves, "Retour", new Progress());
		Map<String, Object> host = Nbt.read(back.resolve("playerdata/" + HOST + ".dat")).root();
		assertEquals("minecraft:overworld", host.get("Dimension"));
		assertEquals(List.of(100.5, 70.0, -2.5), ((Nbt.Listing) host.get("Pos")).values());
		assertEquals(host.get("Pos"), Nbt.map(Nbt.map(host, "RootVehicle"), "Entity").get("Pos"));
		assertFalse(host.containsKey("WorldUUIDMost") || host.containsKey("WorldUUIDLeast"));
		Map<String, Object> friend = Nbt.read(back.resolve("playerdata/" + FRIEND + ".dat")).root();
		assertEquals("terralith:sky/high", friend.get("Dimension"));
		assertEquals(far, friend.get("Pos"));
		assertFalse(friend.containsKey("WorldUUIDMost"));
		assertEquals(OLD, Files.getLastModifiedTime(back.resolve("playerdata/" + FRIEND + ".dat")));
	}

	// ---- Ce que le joueur doit savoir ----

	@Test
	void refusesAWorldNewerThanThisGame() throws IOException {
		SavedServer server = server(ServerKind.VANILLA, "26.4.1");
		Worlds.toServer(recentSave("Neuf"), server, new Progress());
		assertEquals(Reason.GAME_TOO_OLD, refusal(() -> toSolo(server, STEVE, V1_21_1, false)));
		assertEquals(List.of("Neuf"), names(saves));
		assertTrue(Files.exists(toSolo(server, STEVE, V26_4_1, false)));
		assertEquals(V1_21_1, Worlds.dataVersion(new ByteArrayInputStream("{\"id\": \"1.21.1\", \"world_version\": 3955}".getBytes())));
		assertEquals(-1, Worlds.dataVersion(new ByteArrayInputStream("rien".getBytes())));
		assertEquals(-1, Worlds.dataVersion((InputStream) null));
	}

	@Test
	void tellsWhenThereAreTwoNethers() throws IOException {
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		// Posé à la main, et Paper n'a pas pu sortir le Nether du monde : il en a créé un autre.
		Files.move(oldSave("Monde"), server.directory().resolve("world"));
		assertEquals(List.of(), Worlds.doubled(server));
		write(server.directory().resolve("world_nether/DIM-1/region/r.0.0.mca"), "");
		assertEquals(List.of(), Worlds.doubled(server), "personne n'y est allé");
		assertEquals("nether", Files.readString(toSolo(server, null, -1, false).resolve("DIM-1/region/r.0.0.mca")));
		write(server.directory().resolve("world_nether/DIM-1/region/r.0.0.mca"), "tout neuf");
		assertEquals(List.of("world/DIM-1"), Worlds.doubled(server));
		assertEquals("tout neuf", Files.readString(toSolo(server, null, -1, false).resolve("DIM-1/region/r.0.0.mca")));
		Path back = toSolo(server, null, -1, true);
		assertEquals("nether", Files.readString(back.resolve("DIM-1/region/r.0.0.mca")));
		assertEquals("end", Files.readString(back.resolve("DIM1/region/r.0.0.mca")));
	}

	@Test
	void twoWorldsNeverShowTheSameName() throws IOException {
		Path first = oldSave("Ma survie");
		// Le nom montré, pas celui du dossier.
		Replace.move(first, saves.resolve("dossier"));
		SavedServer server = server(ServerKind.VANILLA, "1.21.1");
		Worlds.toServer(saves.resolve("dossier"), server, new Progress());
		List<String> shown = new ArrayList<>();
		for (int i = 0; i < 3; i++) shown.add((String) data(Worlds.toSolo(server, saves, "Ma survie", new Progress())).get("LevelName"));
		assertEquals(List.of("Ma survie (serveur)", "Ma survie (serveur) 2", "Ma survie (serveur) 3"), shown);
	}

	@Test
	void choicesMadeInSoloFollowTheWorld() throws IOException {
		Path save = oldSave("Monde");
		String choices = "{\"format\": 1, \"players\": 12, \"viewDistance\": 0, \"spawnProtection\": 5, \"idleMinutes\": 30, \"welcome\": \"\", \"pvp\": false}";
		write(save.resolve("portcraft-reglages.json"), choices);
		Map<String, String> wanted = Map.of("pvp", "false", "max-players", "12", "spawn-protection", "5", "player-idle-timeout", "30");
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		write(server.directory().resolve("server.properties"), "pvp=true\nspawn-protection=0\n");
		Worlds.toServer(save, server, new Progress());
		for (String key : wanted.keySet()) assertEquals(wanted.get(key), property(server, key), key);

		Setup.discard(directory, server.directory());
		server = server(ServerKind.PLUGINS, "1.21.11");
		Worlds.toServer(save, server, new Progress());
		assertNull(property(server, "pvp"), "c'est une règle du monde depuis la 1.21.9");
		assertEquals("12", property(server, "max-players"));

		for (String damaged : List.of("", "{", "[]", "{\"players\": \"beaucoup\"}", choices.replace("30", "null"))) {
			Setup.discard(directory, server.directory());
			server = server(ServerKind.PLUGINS, "1.21.1");
			write(save.resolve("portcraft-reglages.json"), damaged);
			Worlds.toServer(save, server, new Progress());
			for (String key : wanted.keySet()) assertNull(property(server, key), key + " avec " + damaged);
		}
	}

	@Test
	void aFullDiskIsNotAnUnknownOne() throws IOException {
		Cargo cargo = new Cargo();
		cargo.add(oldSave("Monde").resolve("level.dat"), "level.dat");
		assertEquals(Reason.DISK_FULL, refusal(() -> cargo.requireRoom(0)));
		cargo.requireRoom(-1);
		cargo.requireRoom(Long.MAX_VALUE);
	}

	// ---- Copies de secours ----

	@Test
	void backUpHoldsTheWholeWorldWithItsDates() throws IOException {
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		Worlds.toServer(oldSave("Monde"), server, new Progress());
		playOnOldPaper(server.directory());
		write(server.directory().resolve("plugins/LuckPerms/config.yml"), "a: b");
		write(server.directory().resolve("world_creatif/level.dat"), map("Data", map()));
		write(server.directory().resolve("world_creatif/region/r.0.0.mca"), "constructions");
		write(server.directory().resolve("arene/level.dat_old"), map("Data", map()));
		write(server.directory().resolve("world_notes/idees.txt"), "ceci n'est pas un monde");
		// Minecraft relirait l'exemplaire de rechange : le ciel d'un pack de données fait partie du monde.
		write(server.directory().resolve("world/level.dat"), new byte[200]);
		assertEquals(List.of("world", "world_nether", "world_the_end", "world_terralith_sky/high", "arene", "world_creatif"), Worlds.backedUp(server));
		// Une archive arrondit les dates à la seconde.
		Files.setLastModifiedTime(server.directory().resolve("world/playerdata/" + HOST + ".dat"), OLD);
		Path archive = Worlds.backUp(server, new Progress());

		assertEquals(server.directory().resolve("sauvegardes"), archive.getParent());
		assertTrue(archive.getFileName().toString().matches("world-\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d-\\d\\d\\.zip"), archive.toString());
		Map<String, String> expected = new TreeMap<>();
		content(server.directory()).forEach((name, value) -> {
			if (name.matches("(?:world|arene).*") && !name.startsWith("world_notes") && !name.endsWith("session.lock")) expected.put(name, value);
		});
		// Le dossier d'une dimension « sky/high », dont seul le second étage est un monde.
		expected.remove("world_terralith_sky/");
		Map<String, String> held = new TreeMap<>();
		try (ZipFile zip = new ZipFile(archive.toFile())) {
			for (ZipEntry entry : Collections.list(zip.entries())) {
				held.put(entry.getName(), entry.isDirectory() ? "" : Arrays.hashCode(zip.getInputStream(entry).readAllBytes()) + " "
						+ entry.getLastModifiedTime());
			}
		}
		assertEquals(expected, held);
	}

	@Test
	void keepsTheLatestBackUpsAndEveryOtherFile() throws IOException {
		SavedServer server = server(ServerKind.VANILLA, "1.21.1");
		Worlds.toServer(oldSave("Monde"), server, new Progress());
		Path folder = server.directory().resolve("sauvegardes");
		List<String> kept = new ArrayList<>(List.of("world-2020-01-01.zip", "mes photos.zip", "autre-2020-01-01_00-00-00.zip", "world-2020-01-01_00-00-00.zip.txt"));
		for (String name : kept) write(folder.resolve(name), "au joueur");
		for (int day = 1; day <= 6; day++) write(folder.resolve("world-2025-01-0" + day + "_12-00-00.zip"), "ancienne");
		write(folder.resolve("world-2025-01-09_12-00-00.zip.part"), "inachevée");
		// Une horloge un jour mal réglée ne doit pas faire jeter la copie du jour.
		write(folder.resolve("world-2099-01-01_12-00-00.zip"), "du futur");

		Path archive = Worlds.backUp(server, new Progress());
		kept.addAll(List.of(archive.getFileName().toString(), "world-2099-01-01_12-00-00.zip", "world-2025-01-06_12-00-00.zip", "world-2025-01-05_12-00-00.zip",
				"world-2025-01-04_12-00-00.zip"));
		assertEquals(kept.stream().sorted().toList(), names(folder));
		Worlds.backUp(server, new Progress());
		assertTrue(Files.exists(archive));
	}

	// ---- Petites choses ----

	@Test
	void followsTheFolderPaperUsesForWorlds() throws IOException {
		Path save = oldSave("Monde");
		SavedServer server = server(ServerKind.PLUGINS, "1.21.1");
		write(server.directory().resolve("bukkit.yml"), "# world-container: non\nsettings:\n  allow-end: true\n  world-container: 'mes mondes'  # ici\n");
		assertEquals(Reason.FILES, refusal(() -> Worlds.toServer(save, server, new Progress())));
		Files.createDirectories(server.directory().resolve("mes mondes"));
		Files.move(save, server.directory().resolve("mes mondes/world"));
		assertTrue(Worlds.hasWorld(server));
		assertTrue(Files.exists(Worlds.toSolo(server, saves, "Retour", new Progress()).resolve("level.dat")));
	}

	@Test
	void anUnreadableServerIsNotAServerWithoutAWorld() throws IOException {
		SavedServer server = server(ServerKind.VANILLA, "1.21.1");
		assertFalse(Worlds.hasWorld(server));
		write(server.directory().resolve("server.properties"), "level-name=../ailleurs\n");
		assertTrue(Worlds.hasWorld(server), "le joueur doit apprendre la vraie raison");
	}

	@Test
	void measuresFolders() throws IOException {
		Path save = oldSave("Monde");
		assertEquals(0, Worlds.size(directory.resolve("absent")));
		long size = Worlds.size(save);
		assertTrue(size > 300_000 && size < 310_000, Long.toString(size));
	}

	@Test
	void givesFoldersNamesThatWindowsAccepts() {
		assertEquals("Ma survie d'été", Worlds.folderName(" Ma survie d'été "));
		assertEquals("a_b_c", Worlds.folderName("a/b:c"));
		assertEquals("Monde", Worlds.folderName(" .. "));
		assertEquals("Monde", Worlds.folderName(""));
		assertEquals("cache", Worlds.folderName(".cache. "));
		assertEquals("_CON", Worlds.folderName("CON"));
		assertEquals("_nul.txt", Worlds.folderName("nul.txt"));
		assertEquals("console", Worlds.folderName("console"));
		assertTrue(Worlds.folderName("é".repeat(200)).length() <= 64);
		assertTrue(Worlds.folderName("x" + "\ud83d\ude00".repeat(100)).endsWith("\ud83d\ude00"));
	}
}
