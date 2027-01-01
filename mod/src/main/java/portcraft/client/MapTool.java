package portcraft.client;

import portcraft.server.Effort;

/**
 * Un autre mod qui crée d'avance un morceau de la carte du monde solo en cours. Il peut manquer ou changer de version : tout passe par la
 * réflexion, et une erreur arrête la préparation sans gêner la partie. S'emploie depuis le fil du jeu.
 */
interface MapTool {
	enum Stage {
		/** Cet autre mod finit de s'installer dans le monde. */
		WAITING,
		WORKING, DONE,
		/** Arrêtée par quelqu'un d'autre que nous, avec une commande par exemple. */
		STOPPED,
		/** Il faisait déjà ce travail avant nous. */
		BUSY
	}

	void effort(Effort effort) throws ReflectiveOperationException;

	/**
	 * Commence dès que possible, puis suit l'avancement. À appeler à chaque tick.
	 *
	 * @param paused vrai si le jeu est en pause : personne ne joue, le serveur n'a alors personne à faire attendre
	 */
	Stage follow(boolean paused) throws ReflectiveOperationException;

	/** Ce qui est fait, entre 0 et 1. */
	double part() throws ReflectiveOperationException;

	/** Arrête, et rend ses réglages au joueur. Sans effet la seconde fois. Depuis n'importe quel fil. */
	void stop();
}
