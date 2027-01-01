package portcraft.server;

import java.util.ArrayDeque;
import java.util.Deque;

/** La vitesse d'un long travail et le temps qu'il lui reste, d'après sa dernière minute : les débuts ne comptent plus quand il ralentit. */
public final class Pace {
	private static final long WINDOW = 60_000;
	/** En dessous, la mesure sauterait dans tous les sens. */
	private static final long ENOUGH = 4_000;
	private static final long STEP = 1_000;

	private record Mark(long at, double done) {
	}

	private final Deque<Mark> marks = new ArrayDeque<>();

	/**
	 * @param now en millisecondes
	 * @param done ce qui est fait depuis le début
	 */
	public void mark(long now, double done) {
		Mark last = marks.peekLast();
		// Un travail repris à zéro, ou une horloge remise à l'heure.
		if (last != null && (done < last.done || now < last.at)) marks.clear();
		else if (last != null && now - last.at < STEP) return;
		marks.addLast(new Mark(now, done));
		while (now - marks.getFirst().at > WINDOW) marks.removeFirst();
	}

	/** Par seconde, ou -1 tant qu'on ne sait pas. */
	public double perSecond() {
		if (marks.size() < 2) return -1;
		long time = marks.getLast().at - marks.getFirst().at;
		return time < ENOUGH ? -1 : (marks.getLast().done - marks.getFirst().done) * 1000 / time;
	}

	/** En secondes, ou -1 tant qu'on ne sait pas. */
	public long left(double total) {
		double speed = perSecond();
		return speed <= 0 ? -1 : Math.max(0, Math.round((total - marks.getLast().done) / speed));
	}
}
