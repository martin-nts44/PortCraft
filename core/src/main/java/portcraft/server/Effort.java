package portcraft.server;

/** Ce que la préparation de la carte peut prendre du processeur. C'est le joueur qui choisit. */
public enum Effort {
	/** Pour jouer pendant ce temps. */
	GENTLE(8, 0.5, 6, 10),
	STEADY(4, 1, 20, 40),
	/** Tout le processeur, sauf un fil : le jeu doit encore pouvoir dessiner l'écran. */
	FULL(1, 1, 0, 0);

	private final int share;
	private final double busy;
	private final int atOnce;
	private final int perSecond;

	Effort(int share, double busy, int atOnce, int perSecond) {
		this.share = share;
		this.busy = busy;
		this.atOnce = atOnce;
		this.perSecond = perSecond;
	}

	/**
	 * Les fils à donner à Distant Horizons. Jamais un seul si le PC en a plus de deux : il s'en sert aussi pour dessiner au loin, et la
	 * préparation le lui prendrait.
	 */
	public int threads(int processors) {
		return Math.max(1, Math.min(processors - 1, Math.max(2, processors / share)));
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
