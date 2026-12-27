package portcraft.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IdentityTest {
	@TempDir
	Path folder;

	@Test
	void staysTheSameBetweenGames() throws Exception {
		Path file = folder.resolve("portcraft/identite");
		Identity first = Identity.loadOrCreate(file);
		assertArrayEquals(first.publicKey(), Identity.loadOrCreate(file).publicKey());
		assertTrue(Identity.verify(first.publicKey(), new byte[] {4}, Identity.loadOrCreate(file).sign(new byte[] {4})));
		try (var files = Files.list(file.getParent())) {
			assertEquals(1, files.count());
		}
	}

	@Test
	void aDamagedFileIsKeptAsideAndReplaced() throws Exception {
		Path file = folder.resolve("identite");
		for (String damaged : new String[] {"", "abc", "????\n????\n"}) {
			Files.writeString(file, damaged);
			assertNotNull(Identity.loadOrCreate(file));
			assertEquals(damaged, Files.readString(folder.resolve("identite.illisible")));
		}
	}

	@Test
	void signaturesOnlyFitTheirMessageAndKey() throws Exception {
		Identity one = Identity.loadOrCreate(folder.resolve("un")), two = Identity.loadOrCreate(folder.resolve("deux"));
		byte[] proof = one.sign(new byte[] {1, 2});
		assertTrue(Identity.verify(one.publicKey(), new byte[] {1, 2}, proof));
		assertFalse(Identity.verify(one.publicKey(), new byte[] {1, 3}, proof));
		assertFalse(Identity.verify(two.publicKey(), new byte[] {1, 2}, proof));
		assertFalse(Identity.verify(new byte[3], new byte[] {1, 2}, proof));
		assertNotEquals(Identity.idOf(one.publicKey()), Identity.idOf(two.publicKey()));
	}
}
