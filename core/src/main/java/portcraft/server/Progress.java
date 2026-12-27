package portcraft.server;

/**
 * Où en est un travail long. Écrit par le fil qui travaille, lu par l'interface quand elle veut.
 * L'interface annule en appelant {@link #cancel()} ; le travail s'arrête alors à la première occasion.
 */
public final class Progress {
	public enum Step {
		/** Demander quelle version prendre. */
		LOOKING,
		DOWNLOADING,
		/** Exécuter l'installateur du serveur. */
		INSTALLING,
		/** Copier un monde ou des mods. */
		COPYING
	}

	private volatile Step step = Step.LOOKING;
	/** Ce qui est en cours, à montrer tel quel : un nom de fichier ou de projet. Jamais {@code null}. */
	private volatile String detail = "";
	private volatile double part = -1;
	private volatile boolean cancelled;

	public void at(Step step, String detail) {
		this.step = step;
		this.detail = detail;
		part = -1;
	}

	/** De 0 à 1. */
	public void part(double part) {
		this.part = part;
	}

	public Step step() {
		return step;
	}

	public String detail() {
		return detail;
	}

	/** De 0 à 100, ou -1 si la durée est inconnue. */
	public int percent() {
		return part < 0 ? -1 : (int) Math.min(100, part * 100);
	}

	public void cancel() {
		cancelled = true;
	}

	/** À appeler souvent pendant un travail long. */
	public void check() throws ServerException {
		if (cancelled || Thread.currentThread().isInterrupted()) throw new ServerException(ServerException.Reason.CANCELLED, "annulé");
	}
}
