package portcraft.server;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExposureTest {
	@TempDir
	Path folder;

	private SavedServer server(boolean created) {
		return new SavedServer("un", "Essai", folder, Launch.jar("paper.jar"), ServerKind.PLUGINS, "Paper", "1.21.1", 2048, created);
	}

	private void properties(String content) throws IOException {
		Files.writeString(folder.resolve("server.properties"), content);
	}

	@Test
	void asksOnlyForAnOpenServerThePlayerAlreadyHad() throws IOException {
		assertTrue(Exposure.undecided(server(false)), "pas encore de réglages");
		properties("server-ip=\nserver-port=25565\n");
		assertTrue(Exposure.undecided(server(false)));
		assertFalse(Exposure.undecided(server(true)));
		for (String chosen : new String[] {"127.0.0.1", "192.168.1.20", "0.0.0.0"}) {
			properties("server-ip=" + chosen + "\n");
			assertFalse(Exposure.undecided(server(false)), chosen);
		}
	}

	@Test
	void limitsAndKeepsTheOriginal() throws IOException {
		String before = "#Minecraft server properties\nmotd=Chez Zoé\nserver-ip=\nserver-port=25570\n";
		properties(before);
		Exposure.limit(server(false));
		assertEquals(before.replace("server-ip=", "server-ip=127.0.0.1"), Files.readString(folder.resolve("server.properties")));
		assertEquals(before, Files.readString(folder.resolve("server.properties.avant-portcraft")));
		assertFalse(Exposure.undecided(server(false)));
	}

	@Test
	void limitsAServerNeverStarted() throws IOException {
		Exposure.limit(server(false));
		assertEquals("127.0.0.1", ServerProperties.load(folder).get("server-ip"));
	}

	@Test
	void remembersThatItIsMeantToBeOpen() throws IOException {
		properties("server-ip=\n");
		Exposure.allow(server(false));
		assertFalse(Exposure.undecided(server(false)));
		assertEquals("server-ip=\n", Files.readString(folder.resolve("server.properties")));
	}
}
