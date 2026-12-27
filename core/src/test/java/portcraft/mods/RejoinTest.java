package portcraft.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import portcraft.core.Invite;

class RejoinTest {
	private static final Instant NOW = Instant.parse("2026-12-24T20:00:00Z");

	@TempDir
	Path directory;

	private static Invite invite() {
		return new Invite("some-tunnel-name", Invite.newSecret(), 767, "1.21.1", Invite.newWorld());
	}

	private List<Path> files() throws IOException {
		try (Stream<Path> files = Files.list(directory)) {
			return files.toList();
		}
	}

	@Test
	void comesBackUntilItHasServed() throws IOException {
		Invite invite = invite();
		Rejoin.keep(directory, invite(), "Un autre", NOW);
		Rejoin.keep(directory, invite, "Alex\n", NOW);
		Rejoin rejoin = Rejoin.read(directory, NOW.plus(Duration.ofMinutes(119)));
		assertEquals(invite.encode(), rejoin.invite().encode());
		assertEquals("Alex", rejoin.friend());
		assertEquals(1, files().size());
		assertNotNull(Rejoin.read(directory, NOW));
		Rejoin.forget(directory);
		assertNull(Rejoin.read(directory, NOW));
		assertTrue(files().isEmpty());
	}

	@Test
	void isErasedAfterTwoHours() throws IOException {
		Rejoin.keep(directory, invite(), "", NOW);
		assertNull(Rejoin.read(directory, NOW.plus(Duration.ofMinutes(121))));
		assertTrue(files().isEmpty());
	}

	@Test
	void aClockSetBackDoesNotKeepIt() throws IOException {
		Rejoin.keep(directory, invite(), "", NOW);
		assertNull(Rejoin.read(directory, NOW.minus(Duration.ofDays(1))));
		assertTrue(files().isEmpty());
	}

	@Test
	void erasesWhatItCannotRead() throws IOException {
		Path file = directory.resolve("rejoindre.txt");
		for (String text : List.of("", "1\n2\n", NOW.toEpochMilli() + "\nPORTCRAFT-abc\nAlex\n", "demain\n" + invite().encode() + "\nAlex\n", "x".repeat(5000))) {
			Files.writeString(file, text);
			assertNull(Rejoin.read(directory, NOW));
			assertFalse(Files.exists(file));
		}
	}
}
