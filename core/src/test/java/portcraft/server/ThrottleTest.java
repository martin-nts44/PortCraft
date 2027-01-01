package portcraft.server;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ThrottleTest {
	private static final long GOOD = 10_000_000;
	private static final long SLOW = 60_000_000;

	private static void seconds(Throttle throttle, int seconds, double load, long tick) {
		for (int i = 0; i < seconds; i++) throttle.follow(load, tick, false);
	}

	@Test
	void usesABigProcessor() {
		Throttle steady = new Throttle(Effort.STEADY, 16);
		assertEquals(4, steady.threads());
		seconds(steady, 20, 0.44, GOOD);
		assertEquals(12, steady.threads());
		seconds(steady, 60, 0.44, GOOD);
		assertEquals(12, steady.threads(), "il en laisse au jeu");

		Throttle gentle = new Throttle(Effort.GENTLE, 16);
		assertEquals(0.5, gentle.busy());
		seconds(gentle, 20, 0.3, GOOD);
		assertEquals(8, gentle.threads());
		assertEquals(1, gentle.busy());
	}

	@Test
	void givesWayToTheGame() {
		Throttle throttle = new Throttle(Effort.STEADY, 16);
		seconds(throttle, 20, 0.44, GOOD);
		seconds(throttle, 1, 0.99, GOOD);
		assertEquals(12, throttle.threads(), "un seul instant chargé ne compte pas");
		seconds(throttle, 1, 0.5, GOOD);
		seconds(throttle, 2, 0.99, GOOD);
		assertEquals(10, throttle.threads());
		seconds(throttle, 15, 0.44, GOOD);
		assertEquals(10, throttle.threads(), "il ne remonte pas aussitôt");
		seconds(throttle, 60, 0.44, SLOW);
		assertEquals(4, throttle.threads(), "le monde a du retard");
		seconds(throttle, 60, 0.44, GOOD);
		for (int i = 0; i < 60; i++) throttle.follow(0.44, GOOD, true);
		assertEquals(4, throttle.threads(), "la liaison vers les amis aussi");
	}

	@Test
	void neverDoesWorseThanAFixedNumber() {
		for (Effort effort : Effort.values()) {
			for (int processors = 1; processors <= 64; processors++) {
				Throttle throttle = new Throttle(effort, processors);
				int fixed = effort.threads(processors);
				seconds(throttle, 200, 0.99, SLOW);
				assertEquals(fixed, throttle.threads(), effort + " sur " + processors);
				seconds(throttle, 200, -1, GOOD);
				assertEquals(fixed, throttle.threads(), "charge inconnue");
				seconds(throttle, 400, 0.01, GOOD);
				assertTrue(throttle.threads() >= fixed && throttle.threads() <= Math.max(1, processors - 1), effort + " sur " + processors);
			}
		}
	}

	@Test
	void readsTheLoadOfThisPc() throws InterruptedException {
		Throttle.load();
		Thread.sleep(300);
		double load = Throttle.load();
		assertTrue(load == -1 || load > 0 && load <= 1, "" + load);
	}
}
