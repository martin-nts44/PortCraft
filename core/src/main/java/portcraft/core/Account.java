package portcraft.core;

import java.util.UUID;

/** Ce que l'identifiant d'un joueur dit de son compte. */
public final class Account {
	private Account() {
	}

	/**
	 * Vrai pour un compte hors ligne. Mojang tire ses identifiants au hasard (version 4) ; un lanceur hors ligne calcule le sien d'après
	 * le pseudo (version 3). Un jeu lancé ainsi ne peut vérifier le compte de personne.
	 */
	public static boolean offline(UUID id) {
		return id.version() != 4;
	}
}
