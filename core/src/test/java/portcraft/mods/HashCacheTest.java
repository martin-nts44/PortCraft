package portcraft.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HashCacheTest {
	private static final String ABC_SHA1 = "a9993e364706816aba3e25717850c26c9cd0d89d";
	private static final String ABC_SHA512 = "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f";
	private static final FileTime THEN = FileTime.fromMillis(1_700_000_000_000L);

	@TempDir
	Path game;
	private Path file;
	private Path jar;

	@BeforeEach
	void prepare() throws IOException {
		file = game.resolve("portcraft/empreintes.json");
		jar = Files.createDirectories(game.resolve("mods é")).resolve("a [1].jar");
		write("abc", THEN);
	}

	private void write(String text, FileTime time) throws IOException {
		Files.writeString(jar, text);
		Files.setLastModifiedTime(jar, time);
	}

	@Test
	void computesBothHashes() throws IOException {
		assertEquals(new HashCache.Hashes(ABC_SHA512, ABC_SHA1, 3), HashCache.open(file).of(jar));
	}

	@Test
	void remembersUntilTheFileChanges() throws IOException {
		HashCache first = HashCache.open(file);
		first.of(jar);
		first.save();
		// Même taille et même date : le fichier n'est pas relu.
		write("xyz", THEN);
		assertEquals(ABC_SHA512, HashCache.open(file).of(jar).sha512());
		write("xyz", FileTime.fromMillis(THEN.toMillis() + 1000));
		String changed = HashCache.open(file).of(jar).sha512();
		assertFalse(changed.equals(ABC_SHA512));
		write("abcd", THEN);
		assertEquals(4, HashCache.open(file).of(jar).size());
	}

	/** Le nom de session de l'hôte n'a rien à faire dans ce fichier. */
	@Test
	void keepsRelativePathsAndForgetsMissingFiles() throws IOException {
		HashCache cache = HashCache.open(file);
		cache.of(jar);
		Path other = Files.writeString(game.resolve("mods é/b.jar"), "b");
		cache.of(other);
		Files.delete(other);
		cache.save();
		String text = Files.readString(file);
		assertTrue(text.startsWith("{\"../mods é/a [1].jar\":[3,"));
		assertFalse(text.contains("b.jar"));
		try (Stream<Path> left = Files.list(file.getParent())) {
			assertEquals(List.of(file), left.toList());
		}
	}

	@Test
	void startsAgainFromADamagedFile() throws IOException {
		Files.createDirectories(file.getParent());
		for (String bad : List.of("", "[", "{\"a\":3}", "{\"../mods é/a [1].jar\":[3," + THEN.toMillis() + ",\"faux\",\"faux\"]}", "{\"\\u0000\":[3,1,\"" + ABC_SHA512 + "\",\"" + ABC_SHA1 + "\"]}")) {
			Files.writeString(file, bad);
			HashCache cache = HashCache.open(file);
			assertEquals(ABC_SHA512, cache.of(jar).sha512(), bad);
			cache.save();
		}
	}

	@Test
	void stopsWhenInterrupted() {
		Thread.currentThread().interrupt();
		try {
			assertThrows(InterruptedIOException.class, () -> HashCache.open(file).of(jar));
		} finally {
			Thread.interrupted();
		}
	}

	@Test
	void failsOnAMissingFile() {
		assertThrows(IOException.class, () -> HashCache.open(file).of(game.resolve("rien.jar")));
	}
}
