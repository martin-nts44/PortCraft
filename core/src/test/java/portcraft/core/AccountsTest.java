package portcraft.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class AccountsTest {
	private static final String KEY = "installation d'Alex", OTHER_KEY = "autre installation";
	private static final UUID REAL = UUID.fromString("11111111-2222-4333-8444-555555555555");
	private static final UUID INVENTED = Account.invented("Alex");

	private final Accounts accounts = new Accounts();
	/** Le temps joué sous chaque identifiant, comme dans les fichiers du monde. */
	private final Map<UUID, Long> played = new HashMap<>();

	private UUID choose(String key, String name, UUID given) {
		return accounts.choose(key, name, given, account -> played.getOrDefault(account, -1L));
	}

	/** Une visite entière : l'ami entre, joue ce temps, et repart. */
	private UUID visit(String key, String name, UUID given, long time) {
		assertFalse(accounts.reserved(key, name, given), "refusé");
		UUID account = choose(key, name, given);
		accounts.arrived(key, name, given, account);
		played.merge(account, time, (before, now) -> Math.max(0, before) + now);
		return account;
	}

	@Test
	void keepsTheSameThingsWhenTheHostSignsIn() {
		assertEquals(INVENTED, visit(KEY, "Alex", INVENTED, 100));
		assertEquals(INVENTED, visit(KEY, "Alex", REAL, 100));
		assertEquals(INVENTED, visit(KEY, "Alex", REAL, 100));
		assertEquals(INVENTED, visit(KEY, "Alex", INVENTED, 100));
	}

	@Test
	void keepsTheSameThingsWhenTheHostGoesOffline() {
		assertEquals(REAL, visit(KEY, "Alex", REAL, 100));
		assertEquals(REAL, visit(KEY, "Alex", INVENTED, 100));
		assertEquals(REAL, visit(KEY, "Alex", REAL, 100));
	}

	@Test
	void findsWhatWasLeftBeforeThisVersion() {
		played.put(INVENTED, 50L);
		assertEquals(INVENTED, visit(KEY, "Alex", REAL, 1));
	}

	@Test
	void oneEveningWithoutVerificationDoesNotReplaceMonthsOfPlay() {
		played.put(REAL, 1_000_000L);
		assertEquals(INVENTED, visit(KEY, "Alex", INVENTED, 100));
		assertEquals(REAL, visit(KEY, "Alex", REAL, 100));
		assertEquals(REAL, visit(KEY, "Alex", INVENTED, 100));
	}

	@Test
	void nobodyElseGetsTheThingsOfAVerifiedFriend() {
		visit(KEY, "Alex", INVENTED, 100);
		visit(KEY, "Alex", REAL, 100);
		assertTrue(accounts.reserved(OTHER_KEY, "Alex", INVENTED));
		assertFalse(accounts.reserved(KEY, "Alex", INVENTED));
		assertFalse(accounts.reserved(OTHER_KEY, "Steve", Account.invented("Steve")));
	}

	@Test
	void someoneWhoTookTheNameFirstLosesItOnceTheRealOneIsVerified() {
		visit(OTHER_KEY, "Alex", INVENTED, 100);
		assertEquals(INVENTED, visit(KEY, "Alex", REAL, 100));
		assertTrue(accounts.reserved(OTHER_KEY, "Alex", INVENTED));
	}

	@Test
	void findsAVerifiedFriendOnAnotherComputer() {
		visit(KEY, "Alex", INVENTED, 100);
		visit(KEY, "Alex", REAL, 100);
		assertEquals(INVENTED, visit(OTHER_KEY, "Alex", REAL, 100));
		assertEquals(INVENTED, visit(OTHER_KEY, "Alex", INVENTED, 100));
	}

	@Test
	void findsAnUnverifiedFriendOnAnotherComputer() {
		visit(KEY, "Alex", INVENTED, 100);
		assertEquals(INVENTED, visit(OTHER_KEY, "Alex", INVENTED, 100));
	}

	@Test
	void aVerifiedFriendMayChangeName() {
		visit(KEY, "Alex", INVENTED, 100);
		visit(KEY, "Alex", REAL, 100);
		assertEquals(INVENTED, visit(KEY, "Alexandra", REAL, 100));
	}

	@Test
	void anotherNameOnTheSameComputerIsSomeoneElse() {
		visit(KEY, "Alex", INVENTED, 100);
		assertEquals(Account.invented("Steve"), visit(KEY, "Steve", Account.invented("Steve"), 100));
		assertEquals(INVENTED, visit(KEY, "Alex", INVENTED, 100));
	}

	@Test
	void anotherAccountThatTakesOverANameStartsAfresh() {
		UUID newcomer = UUID.fromString("22222222-3333-4444-8555-666666666666");
		visit(KEY, "Alex", INVENTED, 100);
		visit(KEY, "Alex", REAL, 100);
		assertEquals(newcomer, visit(OTHER_KEY, "Alex", newcomer, 100));
		assertEquals(INVENTED, visit(KEY, "Alexandra", REAL, 100));
	}

	@Test
	void aForgottenFriendLeavesTheNameFree() {
		visit(KEY, "Alex", INVENTED, 100);
		visit(KEY, "Alex", REAL, 100);
		assertTrue(accounts.forget(KEY));
		assertFalse(accounts.forget(KEY));
		assertEquals(INVENTED, visit(OTHER_KEY, "Alex", INVENTED, 100));
	}

	@Test
	void remembersAVerifiedNameRatherThanManyInventedOnes() {
		visit(KEY, "Alex", INVENTED, 100);
		visit(KEY, "Alex", REAL, 100);
		for (int i = 0; i < 50; i++) visit(KEY, "Nom" + i, Account.invented("Nom" + i), 1);
		assertEquals(Accounts.MAX_NAMES, accounts.all().size());
		assertEquals(INVENTED, choose(KEY, "Alex", INVENTED));
	}

	@Test
	void savesOnlyWhatChanged() {
		assertTrue(accounts.arrived(KEY, "Alex", INVENTED, INVENTED));
		assertFalse(accounts.arrived(KEY, "Alex", INVENTED, INVENTED));
		assertTrue(accounts.arrived(KEY, "Alex", REAL, INVENTED));
		assertFalse(accounts.arrived(KEY, "Alex", REAL, INVENTED));
		assertFalse(accounts.arrived(KEY, "Alex", INVENTED, INVENTED));
	}

	@Test
	void readsBackWhatItWrote() {
		visit(KEY, "Alex", INVENTED, 100);
		visit(KEY, "Alex", REAL, 100);
		visit(OTHER_KEY, "Steve", Account.invented("Steve"), 100);
		assertEquals(accounts.all(), Accounts.of(accounts.json()).all());
		assertEquals(2, accounts.all().size());
		assertThrows(RuntimeException.class, () -> Accounts.of(new com.google.gson.JsonObject()));
	}
}
