package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlacementTest {
	@TempDir
	Path server;

	private List<String> names(Path folder) throws IOException {
		try (Stream<Path> all = Files.list(folder)) {
			return all.map(path -> path.getFileName().toString()).sorted().toList();
		}
	}

	@Test
	void leavesNothingBehind() throws IOException {
		Path plugins = server.resolve("plugins");
		try (Placement placement = new Placement(plugins)) {
			Files.writeString(placement.add("a.jar"), "a");
			placement.commit(List.of());
		}
		try (Placement placement = new Placement(plugins)) {
			// Renoncer en route, comme après une erreur de téléchargement.
			Files.writeString(placement.add("b.jar"), "b");
		}
		assertEquals(List.of("a.jar"), names(plugins));
		assertEquals(List.of("plugins"), names(server));
	}

	@Test
	void removesWhatAnInterruptedOneLeft() throws IOException {
		Path left = Files.createDirectories(server.resolve(WorkFolder.START + "0badcafe"));
		Files.writeString(left.resolve("a.jar"), "a");
		try (Placement first = new Placement(server.resolve("plugins")); Placement second = new Placement(server.resolve("mods"))) {
			Path waiting = Files.writeString(first.add("b.jar"), "b");
			Files.writeString(second.add("c.jar"), "c");
			// Le second fait le ménage lui aussi, mais le premier travaille encore.
			assertTrue(Files.exists(waiting));
			assertTrue(Files.notExists(left));
			first.commit(List.of());
		}
		assertEquals(List.of("plugins"), names(server));
	}
}
