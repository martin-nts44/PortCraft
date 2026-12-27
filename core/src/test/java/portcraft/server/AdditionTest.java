package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AdditionTest {
	@TempDir
	Path directory;

	private SavedServer server(ServerKind kind, String brand, String gameVersion) {
		return new SavedServer("id", "Serveur", directory, Launch.jar("server.jar"), kind, brand, gameVersion, 2048, true);
	}

	private void mod(String id) throws IOException {
		Path mods = Files.createDirectories(directory.resolve("mods"));
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(mods.resolve("un nom au hasard.jar")))) {
			zip.putNextEntry(new ZipEntry("fabric.mod.json"));
			zip.write(("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1\"}").getBytes(StandardCharsets.UTF_8));
		}
	}

	@Test
	void knowsWhereEachToolExists() {
		for (Addition each : Addition.values()) {
			assertTrue(each.available(ServerKind.MODS, "Fabric", "1.21.1"));
			assertTrue(each.available(ServerKind.MODS, "NeoForge", "1.21.1"));
			assertTrue(each.available(ServerKind.PLUGINS, "Paper", "1.21.11"));
			assertFalse(each.available(ServerKind.MODS, "Forge", "1.21.1"), "Portcraft n'installe pas de serveur Forge");
			assertFalse(each.available(ServerKind.VANILLA, "Vanilla", "1.21.1"));
			assertFalse(each.available(ServerKind.PLUGINS, "Paper", null));
			assertFalse(each.available(ServerKind.PLUGINS, "Paper", "27.1"));
		}
		assertFalse(Addition.DISTANT_HORIZONS.available(ServerKind.MODS, "Fabric", "1.21.2"));
		assertTrue(Addition.DISTANT_HORIZONS.available(ServerKind.MODS, "Fabric", "26.4.1"));
		assertFalse(Addition.DISTANT_HORIZONS.available(ServerKind.PLUGINS, "Paper", "26.4"));
		assertFalse(Addition.OFFLINE_ACCOUNTS.available(ServerKind.MODS, "Fabric", "26.4.1"));
	}

	@Test
	void keepsTheVersionTheHostPlaysWith() throws IOException {
		SavedServer server = server(ServerKind.MODS, "Fabric", "1.21.1");
		assertFalse(Pregeneration.available(server));
		mod("distanthorizons");
		assertTrue(Pregeneration.available(server));
		// Sans rien demander au réseau.
		assertEquals(List.of(), Addition.DISTANT_HORIZONS.install(server, new Progress()).files());
		assertFalse(Pregeneration.available(server(ServerKind.PLUGINS, "Paper", "1.21.1")));
	}

	@Test
	void preparesTheMapWithoutTakingTheWholePc() {
		List<String> commands = Pregeneration.start(64, 16);
		assertEquals("dh config threading.numberOfThreads 4", commands.getFirst());
		assertEquals("dh pregen start minecraft:overworld 0 0 64", commands.getLast());
		assertTrue(commands.contains("dh config generation.bounds.radiusInChunks 64"));
		assertEquals("dh config threading.numberOfThreads 1", Pregeneration.start(32, 2).getFirst());
		assertEquals(2048, Pregeneration.side(64));
		assertThrows(IllegalArgumentException.class, () -> Pregeneration.start(16, 8));
	}

	@Test
	void neverAsksAFriendForTheSkinTool() {
		assertTrue(OtherVersions.hostOnly("skinrestorer"));
		assertFalse(OtherVersions.hostOnly("distanthorizons"));
	}
}
