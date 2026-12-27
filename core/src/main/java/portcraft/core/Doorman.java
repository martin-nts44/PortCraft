package portcraft.core;

import java.util.concurrent.CompletableFuture;

/** Décide qui entre. Appelé une fois par arrivée, hors du fil du jeu. */
@FunctionalInterface
public interface Doorman {
	enum Answer { ACCEPT, REFUSE, BANNED }

	/**
	 * Le résultat peut arriver plus tard, le temps que l'hôte se décide.
	 * Il est annulé si l'ami s'en va ou si personne ne répond.
	 */
	CompletableFuture<Answer> ask(Guest guest);
}
