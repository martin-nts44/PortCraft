package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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

import portcraft.server.Pregeneration.Tool;

class PregenerationTest {
	@TempDir
	Path directory;

	private SavedServer server(ServerKind kind, String brand) {
		return new SavedServer("id", "Serveur", directory, Launch.jar("server.jar"), kind, brand, "1.21.1", 2048, true);
	}

	private void jar(String folder, String entry, String text) throws IOException {
		Path parent = Files.createDirectories(directory.resolve(folder));
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(Files.createTempFile(parent, "un nom au hasard", ".jar")))) {
			zip.putNextEntry(new ZipEntry(entry));
			zip.write(text.getBytes(StandardCharsets.UTF_8));
		}
	}

	private void mod(String id) throws IOException {
		jar("mods", "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1\"}");
	}

	@Test
	void prefersDistantHorizonsToChunky() throws IOException {
		SavedServer server = server(ServerKind.MODS, "Fabric");
		assertNull(Pregeneration.tool(server));
		mod("chunky");
		assertEquals(Tool.CHUNKY, Pregeneration.tool(server));
		mod("distanthorizons");
		assertEquals(Tool.DISTANT_HORIZONS, Pregeneration.tool(server));
	}

	@Test
	void findsChunkyAmongPlugins() throws IOException {
		SavedServer server = server(ServerKind.PLUGINS, "Paper");
		assertNull(Pregeneration.tool(server));
		jar("plugins", "plugin.yml", "name: Chunky\nversion: '1.4.40'\n");
		assertEquals(Tool.CHUNKY, Pregeneration.tool(server));
	}

	@Test
	void givesDistantHorizonsWhatThePlayerChose() {
		List<String> commands = Pregeneration.start(Tool.DISTANT_HORIZONS, 64, Effort.STEADY, 16);
		assertEquals("dh config threading.numberOfThreads 4", commands.getFirst());
		assertEquals("dh pregen start minecraft:overworld 0 0 64", commands.getLast());
		assertTrue(commands.contains("dh config generation.bounds.radiusInChunks 64"));
		assertTrue(commands.contains("dh config threading.threadRunTimeRatio 1.0"));
		assertEquals("dh config threading.numberOfThreads 15", Pregeneration.start(Tool.DISTANT_HORIZONS, 64, Effort.FULL, 16).getFirst());
		assertTrue(Pregeneration.start(Tool.DISTANT_HORIZONS, 64, Effort.GENTLE, 16).contains("dh config threading.threadRunTimeRatio 0.5"));
		assertThrows(IllegalArgumentException.class, () -> Pregeneration.start(Tool.DISTANT_HORIZONS, 16, Effort.GENTLE, 8));
	}

	@Test
	void givesChunkyBlocksAndNotChunks() {
		List<String> commands = Pregeneration.start(Tool.CHUNKY, 64, Effort.GENTLE, 16);
		assertTrue(commands.contains("chunky radius 1024"));
		assertTrue(commands.contains("chunky limit 10"));
		assertTrue(Pregeneration.start(Tool.CHUNKY, 64, Effort.FULL, 16).contains("chunky limit 0"), "0 retire la limite d'avant");
		assertEquals("chunky start", commands.getLast());
		assertEquals(List.of("chunky cancel", "chunky confirm"), Pregeneration.stop(Tool.CHUNKY));
	}

	@Test
	void alwaysLeavesAThreadToTheGame() {
		for (Effort effort : Effort.values()) {
			for (int processors = 2; processors <= 64; processors++) {
				int threads = effort.threads(processors);
				assertTrue(threads >= 1 && threads < processors, effort + " sur " + processors);
				assertTrue(threads >= 2 || processors == 2, effort + " sur " + processors);
			}
			assertEquals(1, effort.threads(1));
			assertTrue(effort.threads(16) <= effort.next().threads(16) || effort == Effort.FULL);
		}
		assertEquals(Effort.GENTLE, Effort.named("autre chose"));
		assertEquals(Effort.FULL, Effort.named("FULL"));
	}

	@Test
	void tellsHowBigTheMapIs() {
		assertEquals(2048, Pregeneration.side(64));
		assertEquals(16384, Pregeneration.chunks(64));
		assertEquals(400L * 1024 * 1024, Pregeneration.bytes(64));
		int radius = Pregeneration.RADII.getFirst();
		for (int i = 0; i < Pregeneration.RADII.size(); i++) radius = Pregeneration.next(radius);
		assertEquals(Pregeneration.RADII.getFirst(), radius);
	}

	@Test
	void measuresItsPace() {
		Pace pace = new Pace();
		assertEquals(-1, pace.left(1000));
		for (int second = 0; second <= 3; second++) pace.mark(second * 1000, second * 10);
		assertEquals(-1, pace.perSecond(), "trop tôt pour le dire");
		for (int second = 4; second <= 30; second++) pace.mark(second * 1000, second * 10);
		assertEquals(10, pace.perSecond(), 0.01);
		assertEquals(70, pace.left(1000));
		// Deux minutes plus tard, à moitié moins vite : seule la dernière minute compte.
		for (int second = 31; second <= 150; second++) pace.mark(second * 1000, 300 + (second - 30) * 5);
		assertEquals(5, pace.perSecond(), 0.01);
		pace.mark(151_000, 0);
		assertEquals(-1, pace.perSecond(), "repris à zéro");
		for (int second = 152; second < 170; second++) pace.mark(second * 1000, 0);
		assertEquals(-1, pace.left(10), "à l'arrêt, le temps restant n'a pas de sens");
		assertFalse(pace.perSecond() > 0);
	}
}
