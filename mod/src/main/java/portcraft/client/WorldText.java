package portcraft.client;

import net.minecraft.network.chat.MutableComponent;

/** Les textes sur les réglages d'un monde solo. Voir {@link Text}, et {@link RuleText} pour les règles du jeu. */
enum WorldText {
	SETTINGS("World settings", "Réglages du monde"),
	SETTINGS_HELP("Difficulty, game rules, number of friends...", "Difficulté, règles du jeu, nombre d'amis..."),
	INTRO("Saved with this world. This doesn't turn cheats on, and advancements keep working.",
			"Gardés avec ce monde. Cela n'active pas les triches, et les progrès comptent toujours."),
	NO_WORLD("Open one of your single-player worlds first. These settings are then in the pause menu, under \"Invite friends\".",
			"Ouvre d'abord un de tes mondes solo. Ces réglages sont ensuite dans le menu pause, sous « Inviter des amis »."),
	WAITING("...", "..."),

	DIFFICULTY("Difficulty: {0}", "Difficulté : {0}"),
	DIFFICULTY_HELP("It applies to everyone in this world, you included.", "Elle vaut pour tous les joueurs de ce monde, toi compris."),
	DIFFICULTY_HARDCORE("A hardcore world always stays on Hard.", "Un monde hardcore reste toujours en Difficile."),
	DIFFICULTY_LOCKED("It is locked. Unlock it with the button next to it.", "Elle est verrouillée. Déverrouille-la avec le bouton d'à côté."),
	LOCK("Locked: {0}", "Verrouillée : {0}"),
	LOCK_HELP("Locked, the difficulty can't be changed by mistake. This button can always unlock it.",
			"Verrouillée, la difficulté ne change plus par erreur. Ce bouton peut toujours la déverrouiller."),
	MODE("Friends' mode: {0}", "Mode des amis : {0}"),
	MODE_HELP("The world's game mode, given to friends unless their role sets another one. Your own mode doesn't change. Your list of worlds shows this one.",
			"Le mode de jeu du monde, donné aux amis sauf si leur rôle en impose un autre. Le tien ne change pas. Ta liste de mondes affiche celui-ci."),
	PVP("Player fights: {0}", "Combats (PvP) : {0}"),
	PVP_HELP("Whether players can hurt each other. A role can also forbid it to some friends only.",
			"Les joueurs peuvent-ils se blesser entre eux ? Un rôle peut aussi l'interdire à certains amis seulement."),
	KEEP_ITEMS("Keep items: {0}", "Garder ses objets : {0}"),
	MONSTERS("Monsters: {0}", "Monstres : {0}"),
	MONSTERS_ABSENT("Your version of Minecraft has no setting for monsters only. To have none, choose the Peaceful difficulty.",
			"Ta version de Minecraft n'a pas de réglage pour les monstres seuls. Pour ne plus en avoir, choisis la difficulté Paisible."),
	CREATURES("Creatures: {0}", "Créatures : {0}"),
	COMMAND_BLOCKS("Command blocks: {0}", "Blocs de commande : {0}"),
	COMMAND_BLOCKS_ALWAYS("Always on in single-player in your version of Minecraft.", "Toujours actifs en solo dans ta version de Minecraft."),

	FRIENDS("For your friends...", "Pour tes amis..."),
	FRIENDS_TITLE("Settings for your friends", "Réglages pour tes amis"),
	FRIENDS_INTRO("Only for friends invited with Portcraft, never for you.", "Seulement pour les amis invités avec Portcraft, jamais pour toi."),
	MOST_PLAYERS("Players at most, you included", "Joueurs au plus, toi compris"),
	MOST_PLAYERS_HELP("Minecraft stops at 8. Each extra friend takes more memory on this PC and more of your connection's upload: with many, the game can slow down for everyone.",
			"Minecraft s'arrête à 8. Chaque ami de plus prend de la mémoire sur ce PC et du débit d'envoi sur ta connexion : à beaucoup, le jeu peut ralentir pour tous."),
	VIEW("Friends' view distance", "Distance de vue des amis"),
	VIEW_HELP("In chunks. Lower, there is less to send to your friends: useful if they lag. Your own view doesn't change.",
			"En chunks. Plus bas, il y a moins à envoyer à tes amis : utile si ça saccade chez eux. Ta vue à toi ne change pas."),
	VIEW_SAME("Like yours", "La tienne"),
	SPAWN("Protected area at spawn", "Zone de départ protégée"),
	SPAWN_HELP("In blocks around the spawn point. Friends can't break, place or use any block there, except those whose role gives commands. Villagers, animals, boats and minecarts aren't protected.",
			"En blocs autour du point d'apparition. Les amis n'y cassent, n'y posent et n'y utilisent aucun bloc, sauf ceux dont le rôle donne les commandes. Villageois, animaux, bateaux et wagonnets ne sont pas protégés."),
	NONE("None", "Aucune"),
	IDLE("Send away idle friends", "Renvoyer les inactifs"),
	IDLE_HELP("A friend who no longer moves leaves the game. They can come back right away with the same invite.",
			"Un ami qui ne bouge plus quitte la partie. Il peut revenir aussitôt avec la même invitation."),
	NEVER("Never", "Jamais"),
	MINUTES("{0} min", "{0} min"),
	WELCOME("Welcome message", "Message d'accueil"),
	WELCOME_HINT("Shown to each friend who joins", "Montré à chaque ami qui entre"),

	RULES("Game rules...", "Règles du jeu..."),
	RULES_TITLE("Game rules", "Règles du jeu"),
	RULES_SHOWN("Show: {0}", "Voir : {0}"),
	RULES_USEFUL("most useful", "les plus utiles"),
	RULES_ALL("all", "toutes"),
	RULES_SEARCH("Search", "Chercher"),
	RULES_READING("Reading the rules...", "Lecture des règles..."),
	RULES_NONE("No rule matches.", "Aucune règle ne correspond."),
	RULE_LINE("{0}: {1}", "{0} : {1}"),
	RULE_ORIGINAL("In a new world: {0}", "Dans un monde neuf : {0}"),
	RULE_NAME("In commands: {0}", "Dans les commandes : {0}"),
	NUMBER_BETWEEN("From {0} to {1}", "De {0} à {1}"),
	NUMBER_LEAST("{0} or more", "{0} ou plus"),
	NUMBER_APPLY("Apply", "Valider"),

	PLUGINS("Plugins or LuckPerms here?", "Plugins ou LuckPerms ici ?"),
	PLUGINS_TITLE("Do you want plugins or LuckPerms in this world?", "Tu veux des plugins ou LuckPerms dans ce monde ?"),
	PLUGINS_NOT_HERE("A single-player world can't load any, even when it is open to your friends.",
			"Un monde solo ne peut pas en charger, même ouvert à tes amis."),
	PLUGINS_COPY("Portcraft can copy it into a plugin server on this PC. Your world doesn't change.",
			"Portcraft peut le copier dans un serveur à plugins, sur ce PC. Ton monde, lui, ne change pas."),
	PLUGINS_PATH("To do it: save and quit this world, then on the title screen open Portcraft, \"{0}\", \"{1}\".",
			"Pour le faire : enregistre et quitte ce monde, puis à l'écran titre ouvre Portcraft, « {0} », « {1} »."),
	PLUGINS_ROLES("Without plugins, roles already decide what each friend may do.", "Sans plugins, les rôles règlent déjà ce que chaque ami a le droit de faire.");

	private final String english;
	private final String french;

	WorldText(String english, String french) {
		this.english = english;
		this.french = french;
	}

	MutableComponent get(Object... values) {
		return Text.pick(english, french, values);
	}
}
