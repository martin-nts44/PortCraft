package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingsFileTest {
	@TempDir
	Path directory;

	private final AtomicBoolean running = new AtomicBoolean();
	private SettingsFile settings;

	@BeforeEach
	void prepare() throws IOException {
		settings = new SettingsFile(directory, Duration.ofMillis(10));
		server("difficulty=easy", "max-players=20", "motd=Avant");
	}

	@AfterEach
	void stop() throws InterruptedException {
		running.set(false);
		Thread.sleep(50);
	}

	/** Le serveur réécrit tout le fichier avec ce qu'il a en mémoire. */
	private void server(String... lines) throws IOException {
		Files.writeString(settings.path(), "#Minecraft server properties\n" + String.join("\n", lines) + "\n");
	}

	private String now(String key) throws IOException {
		return settings.read().get(key);
	}

	private void await(String key, String value) throws IOException, InterruptedException {
		for (int i = 0; i < 100 && !Objects.equals(value, now(key)); i++) Thread.sleep(10);
		assertEquals(value, now(key), key);
	}

	private void set(String key, String value) throws IOException {
		Map<String, String> changes = new HashMap<>();
		changes.put(key, value);
		settings.write(changes, running::get);
	}

	@Test
	void changesOnlyWhatIsAsked() throws IOException {
		assertEquals("Avant", now("motd"));
		// Quelqu'un change le fichier après notre lecture.
		server("difficulty=easy", "max-players=5", "motd=Autre");
		set("difficulty", "hard");
		assertEquals("hard", now("difficulty"));
		assertEquals("5", now("max-players"));
		assertEquals("Autre", now("motd"));
		set("motd", null);
		assertNull(now("motd"));
	}

	@Test
	void putsBackWhatARunningServerErases() throws Exception {
		running.set(true);
		set("difficulty", "hard");
		set("max-players", "8");
		set("max-players", "9");
		server("difficulty=easy", "max-players=20", "motd=Avant", "white-list=true");
		await("difficulty", "hard");
		await("max-players", "9");
		assertEquals("true", now("white-list"), "le changement fait par le serveur est gardé");
		server("difficulty=easy", "max-players=20", "motd=Avant");
		await("difficulty", "hard");
	}

	@Test
	void anotherChoiceWins() throws Exception {
		running.set(true);
		set("difficulty", "hard");
		set("max-players", "9");
		server("difficulty=peaceful", "max-players=20");
		await("max-players", "9");
		assertEquals("peaceful", now("difficulty"));
	}

	/** « Appliquer maintenant » : une fois que le serveur connaît la valeur, un joueur peut la rechanger en jeu. */
	@Test
	void forgetsWhatTheServerKnows() throws Exception {
		running.set(true);
		set("difficulty", "hard");
		set("max-players", "9");
		server("difficulty=hard", "max-players=20");
		await("max-players", "9");
		server("difficulty=easy", "max-players=20");
		await("max-players", "9");
		assertEquals("easy", now("difficulty"));
	}

	@Test
	void aMissingKeyMayBeFilledByTheServer() throws Exception {
		running.set(true);
		set("pvp", "false");
		server("difficulty=easy", "pvp=true", "motd=Avant");
		await("pvp", "false");
		set("motd", null);
		server("difficulty=easy", "pvp=false", "motd=Avant");
		await("motd", null);
	}

	@Test
	void checksOnceMoreAfterTheStop() throws Exception {
		running.set(true);
		set("difficulty", "hard");
		server("difficulty=easy");
		running.set(false);
		await("difficulty", "hard");
		Thread.sleep(60);
		// Le serveur est arrêté : le fichier n'appartient plus qu'au joueur.
		server("difficulty=easy");
		Thread.sleep(100);
		assertEquals("easy", now("difficulty"));
	}

	@Test
	void sameFolderSameFile() {
		assertTrue(SettingsFile.of(directory) == SettingsFile.of(directory.resolve("..").resolve(directory.getFileName())));
	}
}
