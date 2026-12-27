package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerBookTest {
	@TempDir
	Path directory;

	private Found found(String folder, String brand) {
		return new Found(directory.resolve(folder), new Launch(List.of("@user_jvm_args.txt"), List.of("-jar", "s.jar")), ServerKind.PLUGINS, brand, null);
	}

	@Test
	void remembersServers() throws IOException {
		Path file = directory.resolve("servers.json");
		ServerBook book = new ServerBook(file);
		SavedServer one = book.add("  Entre §amis ", found("un", "Paper"), 2048, true);
		SavedServer two = book.add("", found("deux", "Purpur"), 3072, false);
		assertEquals("Entre amis", one.name());
		assertEquals("Serveur", two.name());
		assertEquals(List.of(one, two), new ServerBook(file).all());
		book.save(one.withMemory(4096).withName("Autre"));
		assertEquals("Autre", new ServerBook(file).get(one.id()).name());
		book.remove(two.id());
		assertNull(new ServerBook(file).get(two.id()));
	}

	@Test
	void sameFolderIsTheSameServer() throws IOException {
		ServerBook book = new ServerBook(directory.resolve("servers.json"));
		SavedServer first = book.add("A", found("un", "Paper"), 2048, true);
		SavedServer again = book.add("B", found("x/../un", "Purpur"), 512, false);
		assertEquals(first.id(), again.id());
		assertEquals("A", again.name());
		assertEquals("Purpur", again.brand());
		assertTrue(again.created());
		assertEquals(1, book.all().size());
	}

	@Test
	void setsADamagedFileAside() throws IOException {
		Path file = Files.writeString(directory.resolve("servers.json"), "{ abîmé");
		ServerBook book = new ServerBook(file);
		assertTrue(book.all().isEmpty());
		assertFalse(Files.exists(file));
		assertTrue(book.damaged().getFileName().toString().startsWith("servers.json.abime-"));
		assertEquals("{ abîmé", Files.readString(book.damaged()));
		book.add("A", found("un", "Paper"), 2048, true);
		assertEquals(1, new ServerBook(file).all().size());
		assertNull(new ServerBook(file).damaged());
	}

	@Test
	void readsTheEula() throws IOException {
		assertFalse(Eula.accepted(directory));
		Files.writeString(directory.resolve("eula.txt"), "#commentaire\neula=false\n");
		assertFalse(Eula.accepted(directory));
		Eula.accept(directory);
		assertTrue(Eula.accepted(directory));
	}

	@Test
	void advisesOnMemory() {
		Memory pc = new Memory(16_384, 4096);
		assertEquals(2048, pc.suggested(ServerKind.PLUGINS));
		assertEquals(Memory.Advice.FINE, pc.advice(ServerKind.PLUGINS, 2048));
		assertEquals(Memory.Advice.TIGHT, pc.advice(ServerKind.PLUGINS, 3072));
		assertEquals(Memory.Advice.TOO_MUCH, pc.advice(ServerKind.PLUGINS, 4096));
		assertEquals(Memory.Advice.LOW, pc.advice(ServerKind.PLUGINS, 1024));
		assertEquals(2048, new Memory(4096, 1000).suggested(ServerKind.HYBRID));
		assertEquals(Memory.Advice.FINE, new Memory(0, 0).advice(ServerKind.PLUGINS, 2048));
	}
}
