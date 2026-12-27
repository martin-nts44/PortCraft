package portcraft.roles;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Ce que l'hôte dit à un joueur. L'ami peut jouer dans une autre langue : c'est la sienne qui compte. */
enum Notice {
	NO_BUILD("Your role doesn't let you build here.", "Ton rôle ne permet pas de construire ici."),
	NO_CONTAINERS("Your role doesn't let you open this.", "Ton rôle ne permet pas d'ouvrir ceci."),
	NO_USE("Your role doesn't let you use this.", "Ton rôle ne permet pas d'utiliser ceci."),
	NO_HIT_PLAYERS("Your role doesn't let you hurt players.", "Ton rôle ne permet pas de blesser les joueurs."),
	NO_HIT_MOBS("Your role doesn't let you hurt creatures.", "Ton rôle ne permet pas de blesser les créatures."),
	NEAR_SPAWN("The host protects this area, around the spawn point.", "L'hôte protège cet endroit, autour du point d'apparition."),
	KICKED("The host removed you from this world.", "L'hôte t'a expulsé de ce monde."),
	BANNED("The host banned you from this world.", "L'hôte t'a banni de ce monde."),
	STOPPED("The host stopped sharing.", "L'hôte a arrêté le partage."),
	NAME_RESERVED("Another friend already plays here under this name, with a verified account. Sign in with that Microsoft account. If the host can't check accounts, they first have to forget this player in their list.",
			"Un autre ami joue déjà ici sous ce pseudo, avec un compte vérifié. Connecte-toi avec ce compte Microsoft. Si l'hôte ne peut pas vérifier les comptes, il doit d'abord oublier ce joueur dans sa liste."),
	WRONG_NAME("Your name isn't the one Portcraft announced. Restart the game, then try again.",
			"Ton pseudo n'est pas celui annoncé par Portcraft. Relance le jeu, puis réessaie."),
	ONLY_PORTCRAFT("This world is only open through Portcraft. Ask the host for an invite.",
			"Ce monde n'est ouvert que par Portcraft. Demande une invitation à l'hôte.");

	private final String english;
	private final String french;

	Notice(String english, String french) {
		this.english = english;
		this.french = french;
	}

	static Notice refusing(Permission permission) {
		return switch (permission) {
			case BUILD -> NO_BUILD;
			case CONTAINERS -> NO_CONTAINERS;
			case HIT_PLAYERS -> NO_HIT_PLAYERS;
			case HIT_MOBS -> NO_HIT_MOBS;
			case USE, COMMANDS -> NO_USE;
		};
	}

	Component to(ServerPlayer player) {
		return Component.literal(player.clientInformation().language().startsWith("fr") ? french : english);
	}

	/** Pour quelqu'un dont la langue n'est pas encore connue. */
	Component inBoth() {
		return Component.literal(french + "\n" + english);
	}
}
