package portcraft.server;

import java.lang.management.ManagementFactory;

/**
 * Combien de fils donner à Distant Horizons en ce moment. Un chiffre fixe convient à un PC et pas à un autre : celui-ci part du plus petit, monte
 * tant que le processeur et la partie suivent, et redescend dès qu'ils peinent. À interroger une fois par seconde.
 */
public final class Throttle {
	/** En secondes. Un seul instant chargé ne veut rien dire : le jeu range sa mémoire, ou enregistre le monde. */
	private static final int STRAINED = 2;
	private static final int CALM = 4;
	/** En plus, après être redescendu : sans cela, il remonterait aussitôt vers ce qui n'allait pas. */
	private static final int REST = 15;
	/** La part du processeur à laisser sous la limite avant d'en demander plus. */
	private static final double MARGIN = 0.1;

	private final Effort effort;
	private final int least;
	private final int most;
	private final int step;
	private int threads;
	private int strained;
	private int calm;

	public Throttle(Effort effort, int processors) {
		this.effort = effort;
		least = effort.threads(processors);
		most = effort.most(processors);
		step = Math.max(1, processors / 8);
		threads = least;
	}

	public int threads() {
		return threads;
	}

	/** La part du temps où ces fils travaillent, entre 0 et 1. Ils ne se reposent que si le PC n'a rien à leur donner de plus. */
	public double busy() {
		return threads > least ? 1 : effort.busy();
	}

	/**
	 * @param load la part occupée du processeur, tous programmes compris, entre 0 et 1. Négative si on ne sait pas : il ne monte alors jamais
	 * @param tick ce que dure un tick du serveur, en nanosecondes. 0 si personne n'y joue
	 * @param late vrai si la liaison vers les amis a du retard
	 * @return vrai si le nombre de fils vient de changer
	 */
	public boolean follow(double load, long tick, boolean late) {
		boolean strain = late || load > effort.load() || tick > effort.tick();
		boolean room = !strain && load >= 0 && load < effort.load() - MARGIN && tick < effort.tick() * 2 / 3;
		strained = strain ? strained + 1 : 0;
		calm = room ? calm + 1 : Math.min(calm, 0);
		int before = threads;
		if (strained >= STRAINED && threads > least) {
			threads = Math.max(least, threads - step);
			strained = 0;
			calm = -REST;
		} else if (calm >= CALM && threads < most) {
			threads = Math.min(most, threads + step);
			calm = 0;
		}
		return threads != before;
	}

	/** La part occupée du processeur depuis le dernier appel, tous programmes compris, ou -1 si ce PC ne le dit pas. */
	public static double load() {
		try {
			if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean pc) {
				double load = pc.getCpuLoad();
				// Jamais exactement 0 en jeu : c'est ce qu'il répond avant d'avoir mesuré.
				return load > 0 ? load : -1;
			}
		} catch (RuntimeException | LinkageError absent) {
			// Java sans cette mesure.
		}
		return -1;
	}
}
