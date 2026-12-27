package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerPropertiesTest {
	@TempDir
	Path directory;

	private Path file() {
		return directory.resolve("server.properties");
	}

	/** Ce que lira Minecraft. */
	private Properties readByJava() throws IOException {
		Properties java = new Properties();
		try (var in = Files.newBufferedReader(file())) {
			java.load(in);
		}
		return java;
	}

	@Test
	void keepsEverythingItDoesNotChange() throws IOException {
		String content = "#Minecraft server properties\n#Thu Dec 24 2026\ndifficulty=easy\n\ncle-inconnue = oui \nmotd=A\\u00e9 \\\n   suite\npvp=true\n";
		Files.writeString(file(), content);
		ServerProperties properties = ServerProperties.load(directory);
		assertEquals(List.of("difficulty", "cle-inconnue", "motd", "pvp"), properties.keys());
		assertEquals("Aé suite", properties.get("motd"));
		assertFalse(properties.changed());
		properties.set("difficulty", "easy");
		assertFalse(properties.changed(), "même valeur : rien à enregistrer");
		properties.set("difficulty", "hard");
		assertTrue(properties.changed());
		properties.save();
		assertEquals(content.replace("difficulty=easy", "difficulty=hard"), Files.readString(file()));
		assertEquals(content, Files.readString(directory.resolve("server.properties.avant-portcraft")));
	}

	@Test
	void keepsTheVeryFirstOriginal() throws IOException {
		Files.writeString(file(), "a=1\n");
		for (String value : List.of("2", "3")) {
			ServerProperties properties = ServerProperties.load(directory);
			properties.set("a", value);
			properties.save();
		}
		assertEquals("a=1\n", Files.readString(directory.resolve("server.properties.avant-portcraft")));
	}

	@Test
	void writesAnyValueSoThatMinecraftReadsItBack() throws IOException {
		List<String> values = List.of("", " espace devant", "§aVert é € 😀", "a=b:c#d!e", "C:\\dossier\\", "deux\nlignes\tet tabulation", "minecraft\\:normal");
		ServerProperties properties = ServerProperties.load(directory);
		for (int i = 0; i < values.size(); i++) properties.set("cle" + i, values.get(i));
		properties.set("clé avec espace", "x");
		properties.save();
		Properties java = readByJava();
		ServerProperties again = ServerProperties.load(directory);
		for (int i = 0; i < values.size(); i++) {
			assertEquals(values.get(i), java.getProperty("cle" + i));
			assertEquals(values.get(i), again.get("cle" + i));
		}
		assertEquals("x", java.getProperty("clé avec espace"));
	}

	@Test
	void readsTheOldEncoding() throws IOException {
		Files.write(file(), "motd=Été\n".getBytes(StandardCharsets.ISO_8859_1));
		assertEquals("Été", ServerProperties.load(directory).get("motd"));
	}

	@Test
	void handlesDuplicatesAndRemoval() throws IOException {
		Files.writeString(file(), "a=1\nb=2\na=3");
		ServerProperties properties = ServerProperties.load(directory);
		assertEquals("3", properties.get("a"));
		properties.set("a", "4");
		properties.remove("b");
		properties.remove("absente");
		properties.save();
		assertEquals("a=4\n", Files.readString(file()));
		assertNull(properties.get("b"));
	}

	/** Java ne coupe les lignes que sur \\n et \\r ; « … » enregistré en ANSI devient un autre saut de ligne d'Unicode. */
	@Test
	void cutsLinesLikeMinecraft() throws IOException {
		Files.write(file(), "motd=Bienvenue \u0085 level-name=essai\r\npvp=true\r".getBytes(StandardCharsets.ISO_8859_1));
		ServerProperties properties = ServerProperties.load(directory);
		assertEquals(List.of("motd", "pvp"), properties.keys());
		assertEquals("Bienvenue \u0085 level-name=essai", properties.get("motd"));
	}

	@Test
	void ignoresTheMarkOfOldNotepad() throws IOException {
		Files.writeString(file(), "\uFEFFpvp=true\n");
		assertEquals(List.of("pvp"), ServerProperties.load(directory).keys());
	}

	@Test
	void missingFileIsEmpty() throws IOException {
		ServerProperties properties = ServerProperties.load(directory);
		assertEquals(List.of(), properties.keys());
		properties.set("pvp", "false");
		properties.save();
		assertEquals("false", readByJava().getProperty("pvp"));
		assertFalse(Files.exists(directory.resolve("server.properties.avant-portcraft")));
	}
}
