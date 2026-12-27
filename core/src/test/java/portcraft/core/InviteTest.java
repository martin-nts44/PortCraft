package portcraft.core;

import static org.junit.jupiter.api.Assertions.*;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class InviteTest {
	/** Un code d'exemple au format de la 1.1.0. */
	private static final String OLD_CODE = "PORTCRAFT-AgECAwQFBgcICQoLDA0ODxAAAAMGBzEuMjEuMTFjYWxtLXJpdmVyLXNldmVuLWxhbXBz8C2VhA";

	private final Invite invite = new Invite("calm-river-seven-lamps", Invite.newSecret(), 774, "1.21.11", "00ff17a2b3c4d5e6");

	@Test
	void survivesARoundTrip() throws Exception {
		Invite copy = Invite.decode(invite.encode());
		assertEquals("calm-river-seven-lamps.trycloudflare.com", copy.host());
		assertArrayEquals(invite.secret(), copy.secret());
		assertEquals(774, copy.protocol());
		assertEquals("1.21.11", copy.gameVersion());
		assertEquals("00ff17a2b3c4d5e6", copy.world());
	}

	@Test
	void isFoundInsideAChatMessage() throws Exception {
		assertEquals(invite.host(), Invite.decode("Viens jouer !\n  " + invite.encode() + "  \nà toute").host());
	}

	@Test
	void linkAndCodeLeadToTheSameWorld() throws Exception {
		assertTrue(invite.link().startsWith("https://calm-river-seven-lamps.trycloudflare.com/i#"));
		Invite copy = Invite.decode("Rejoins-moi : <" + invite.link() + "> !");
		assertEquals(invite.host(), copy.host());
		assertArrayEquals(invite.secret(), copy.secret());
	}

	@Test
	void aTrappedLinkCannotChangeTheDestination() throws Exception {
		String trapped = invite.link().replace("https://calm-river-seven-lamps.trycloudflare.com", "https://mechant.example/x.trycloudflare.com");
		assertEquals(invite.host(), Invite.decode(trapped).host());
	}

	@Test
	void rejectsDamagedOrForeignText() {
		String code = invite.encode();
		char last = code.charAt(code.length() - 5);
		String changed = code.substring(0, code.length() - 5) + (last == 'A' ? 'B' : 'A') + code.substring(code.length() - 4);
		for (String text : Arrays.asList(null, "", "bonjour", "PORTCRAFT-", code.substring(0, code.length() - 3), changed, "play.example.com")) {
			PortcraftException e = assertThrows(PortcraftException.class, () -> Invite.decode(text));
			assertEquals(PortcraftException.Reason.BAD_CODE, e.reason());
		}
	}

	@Test
	void cannotPointToAnotherSite() {
		for (String name : new String[] {"evil.com/", "a.b", "a@b", "", "-a", "a#", "A"}) {
			assertThrows(IllegalArgumentException.class, () -> new Invite(name, Invite.newSecret(), 1, "1.21", Invite.newWorld()));
		}
	}

	@Test
	void worldsAreRandomAndSafeInAFileName() {
		assertNotEquals(Invite.newWorld(), Invite.newWorld());
		assertTrue(Invite.validWorld(Invite.newWorld()));
		for (String world : Arrays.asList(null, "", "../../secret.txt", "00FF17A2B3C4D5E6", "00ff17a2b3c4d5e60")) {
			assertFalse(Invite.validWorld(world));
		}
	}

	@Test
	void eachWorldKeepsItsOwnLabel() throws Exception {
		Invite again = new Invite("another-tunnel", Invite.newSecret(), 774, "1.21.11", invite.world());
		assertEquals(invite.label(), again.label());
		assertEquals("127.1.255.24", invite.label());
		for (String world : new String[] {"0000000000000000", "ffffffffffffffff", "fefefefefefefefe"}) {
			String label = new Invite("a", Invite.newSecret(), 1, "1.21", world).label();
			assertTrue(java.net.InetAddress.getByName(label).isLoopbackAddress());
			assertFalse(label.startsWith("127.0.") || label.endsWith(".0") || label.endsWith(".255"), label);
		}
	}

	@Test
	void recognisesAnInviteFromAnOlderVersion() {
		PortcraftException e = assertThrows(PortcraftException.class, () -> Invite.decode(OLD_CODE));
		assertEquals(PortcraftException.Reason.OTHER_MOD_VERSION, e.reason());
	}

	/** Même contenu que la 1.2.0 : seul le numéro du début diffère. */
	@Test
	void recognisesAnInviteFromVersion120() throws Exception {
		byte[] full = Base64.getUrlDecoder().decode(invite.encode().substring(Invite.PREFIX.length()));
		full[0] = 3;
		byte[] check = MessageDigest.getInstance("SHA-256").digest(Arrays.copyOf(full, full.length - 4));
		System.arraycopy(check, 0, full, full.length - 4, 4);
		String code = Invite.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(full);
		PortcraftException e = assertThrows(PortcraftException.class, () -> Invite.decode(code));
		assertEquals(PortcraftException.Reason.OTHER_MOD_VERSION, e.reason());
	}

	@Test
	void neverPrintsItsSecret() {
		assertFalse(invite.toString().contains("calm"));
		assertFalse(invite.encode().contains("calm"));
	}
}
