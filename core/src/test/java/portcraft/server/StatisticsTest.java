package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StatisticsTest {
	@TempDir
	Path folder;

	private SavedServer server() {
		return new SavedServer("un", "Essai", folder, Launch.jar("paper.jar"), ServerKind.PLUGINS, "Paper", "1.21.1", 2048, false);
	}

	@Test
	void turnsThemOffBeforeTheFirstStart() throws IOException {
		assertTrue(Statistics.sent(server()));
		Statistics.send(server(), false);
		assertFalse(Statistics.sent(server()));
		assertEquals("enabled: false\n", Files.readString(folder.resolve("plugins/bStats/config.yml")));
	}

	@Test
	void keepsTheRestOfTheFile() throws IOException {
		Path file = Files.createDirectories(folder.resolve("plugins/bStats")).resolve("config.yml");
		String before = "# bStats collects data\nenabled: true # oui\nserverUuid: abc\nlogFailedRequests: false\n";
		Files.writeString(file, before);
		assertTrue(Statistics.sent(server()));
		Statistics.send(server(), false);
		assertEquals("# bStats collects data\nenabled: false\nserverUuid: abc\nlogFailedRequests: false\n", Files.readString(file));
		Statistics.send(server(), true);
		assertTrue(Statistics.sent(server()));
	}
}
