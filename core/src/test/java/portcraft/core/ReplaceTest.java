package portcraft.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReplaceTest {
	@TempDir
	Path folder;

	@Test
	void replacesTheOldFile() throws IOException {
		Path finished = Files.writeString(folder.resolve("a.part"), "neuf");
		Path wanted = Files.writeString(folder.resolve("a.json"), "ancien");
		Replace.move(finished, wanted);
		assertEquals("neuf", Files.readString(wanted));
		assertFalse(Files.exists(finished));
	}

	/** Sous Windows, un fichier ouvert ainsi refuse d'être remplacé, comme pendant le passage d'un antivirus. */
	@Test
	void waitsForAFileInUse() throws Exception {
		Path finished = Files.writeString(folder.resolve("a.part"), "neuf");
		Path wanted = Files.writeString(folder.resolve("a.json"), "ancien");
		RandomAccessFile held = new RandomAccessFile(wanted.toFile(), "r");
		Thread release = new Thread(() -> {
			try {
				Thread.sleep(60);
				held.close();
			} catch (IOException | InterruptedException e) {
				throw new IllegalStateException(e);
			}
		});
		release.start();
		Replace.move(finished, wanted);
		release.join();
		assertEquals("neuf", Files.readString(wanted));
	}

	@Test
	void saysWhenItCannot() throws IOException {
		Path wanted = Files.writeString(folder.resolve("a.json"), "ancien");
		assertThrows(IOException.class, () -> Replace.move(folder.resolve("absent.part"), wanted));
		assertEquals("ancien", Files.readString(wanted));
	}
}
