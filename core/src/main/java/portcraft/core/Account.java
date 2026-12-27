package portcraft.core;

import java.nio.charset.StandardCharsets;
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

	/** L'identifiant que Minecraft invente pour un joueur dont il n'a pas pu vérifier le compte. */
	public static UUID invented(String name) {
		return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
	}
}
