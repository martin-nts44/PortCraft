package portcraft.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
		assertTrue(Account.offline(Account.invented("Alex")));
		assertTrue(Account.offline(new UUID(0, 0)));
	}

	@Test
	void inventsTheSameIdentifierAsMinecraft() {
		assertEquals(UUID.fromString("b50ad385-829d-3141-a216-7e7d7539ba7f"), Account.invented("Notch"));
	}
}
