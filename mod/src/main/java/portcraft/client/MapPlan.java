package portcraft.client;

import portcraft.server.Effort;
import portcraft.server.Pregeneration.Tool;

/**
 * Ce que le joueur veut préparer.
 *
 * @param radius en chunks, l'un de {@link portcraft.server.Pregeneration#RADII}
 */
public record MapPlan(Tool tool, int radius, Effort effort) {
	/** Pour le prochain monde créé, choisi dans l'écran de création. {@code null} s'il n'a rien demandé. */
	private static MapPlan next;
	/** Vrai dès que la création est lancée : ouvrir un ancien monde ne doit rien préparer. */
	private static boolean creating;

	static MapPlan next() {
		return next;
	}

	static void next(MapPlan plan) {
		next = plan;
	}

	/** L'écran de création s'affiche, peut-être après un retour en arrière. */
	static void choosing() {
		creating = false;
	}

	/** Le joueur vient de lancer la création de son monde. */
	public static void creating() {
		creating = true;
	}

	/** Le joueur est revenu en arrière sans créer de monde. */
	static void forget() {
		next = null;
		creating = false;
	}

	/** Ce qui est à préparer dans le monde qui vient de s'ouvrir, ou {@code null}. Ne répond qu'une fois. */
	static MapPlan take() {
		MapPlan plan = creating ? next : null;
		forget();
		return plan;
	}

	MapPlan with(Effort effort) {
		return new MapPlan(tool, radius, effort);
	}
}
