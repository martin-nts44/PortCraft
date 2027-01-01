package portcraft.server;

/** Ce que la préparation de la carte peut prendre du processeur. C'est le joueur qui choisit. */
public enum Effort {
	/** Pour jouer pendant ce temps. */
	GENTLE(8, 0.5, 6, 10, 0.5, 0.6, 25),
	STEADY(4, 1, 20, 40, 0.75, 0.85, 40),
	/** Tout le processeur, sauf un fil : le jeu doit encore pouvoir dessiner l'écran. */
	FULL(1, 1, 0, 0, 1, 1, 1000);

	private final int share;
	private final double busy;
	private final int atOnce;
	private final int perSecond;
	private final double most;
	private final double load;
	private final long tick;

	Effort(int share, double busy, int atOnce, int perSecond, double most, double load, int tickMillis) {
		this.share = share;
		this.busy = busy;
		this.atOnce = atOnce;
		this.perSecond = perSecond;
		this.most = most;
		this.load = load;
		this.tick = tickMillis * 1_000_000L;
	}

	/**
	 * Les fils à donner à Distant Horizons, quel que soit l'état du PC : voir {@link Throttle} pour aller plus loin. Jamais un seul si le PC en a plus de deux : il s'en sert aussi pour dessiner au loin, et la
	 * préparation le lui prendrait.
	 */
	public int threads(int processors) {
		return Math.max(1, Math.min(processors - 1, Math.max(2, processors / share)));
	}

	/** Les fils à lui donner au plus, quand le PC a de la place. */
	int most(int processors) {
		return Math.max(threads(processors), Math.min(processors - 1, (int) (processors * most)));
	}

	/** Au-delà de cette part occupée du processeur, tous programmes compris, le jeu se sentirait à l'étroit. */
	double load() {
		return load;
	}

	/** Au-delà de cette durée d'un tick, en nanosecondes, le monde n'est pas loin de prendre du retard. Le jeu a 50 ms pour chacun. */
	long tick() {
		return tick;
	}

	/** La part du temps où ces fils travaillent, entre 0 et 1. */
	public double busy() {
		return busy;
	}

	/** Combien de chunks Chunky peut demander à la fois. 0 : autant qu'il veut. */
	public int atOnce() {
		return atOnce;
	}

	/** La limite de Chunky sur un serveur, en chunks par seconde. 0 : aucune. */
	public int perSecond() {
		return perSecond;
	}

	public Effort next() {
		return values()[(ordinal() + 1) % values().length];
	}

	/** {@link #GENTLE} si ce nom est inconnu. */
	public static Effort named(String name) {
		for (Effort each : values()) if (each.name().equals(name)) return each;
		return GENTLE;
	}
}
