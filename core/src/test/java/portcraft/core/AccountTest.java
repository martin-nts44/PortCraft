package portcraft.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class AccountTest {
	@Test
	void knowsAnAccountGivenByMojang() {
		assertFalse(Account.offline(UUID.fromString("11111111-2222-4333-8444-555555555555")));
		assertFalse(Account.offline(UUID.randomUUID()));
	}

	@Test
	void knowsAnAccountInventedFromTheName() {
		assertTrue(Account.offline(UUID.nameUUIDFromBytes("OfflinePlayer:Alex".getBytes(StandardCharsets.UTF_8))));
		assertTrue(Account.offline(new UUID(0, 0)));
	}
}
