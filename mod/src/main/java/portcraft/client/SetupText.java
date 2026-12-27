package portcraft.client;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import net.minecraft.network.chat.MutableComponent;
import portcraft.server.ServerException;
import portcraft.server.ServerKind;

/** Les textes de l'assistant qui crée un serveur. Voir {@link Text}. */
enum SetupText {
	TITLE("New server", "Nouveau serveur"),
	DEFAULT_NAME("My server", "Mon serveur"),
	NAME("Name:", "Nom :"),
	TYPE("Type: {0}", "Type : {0}"),
	TYPE_TO_CHOOSE("Type: to be chosen", "Type : à choisir"),
	TYPE_HELP("What the server can load: plugins, mods, or both.", "Ce que le serveur sait charger : des plugins, des mods, ou les deux."),
	WORLD_NEW("World: a new one", "Monde : un nouveau"),
	WORLD_COPY("World: copy of {0}", "Monde : copie de {0}"),
	WORLD_TO_CHOOSE("World: choose your survival", "Monde : choisis ta survie"),
	WORLD_HELP("A new world, or a copy of one of your single-player worlds.", "Un monde neuf, ou la copie d'un de tes mondes solo."),
	OPTIONS("Options: {0}", "Options : {0}"),
	NO_OPTION("none", "aucune"),
	OPTION_LUCKPERMS("LuckPerms", "LuckPerms"),
	OPTION_VERSIONS("versions", "versions"),
	OPTION_SKINS("skins", "skins"),
	OPTION_HORIZONS("Horizons", "Horizons"),
	SOME_OPTIONS("{0} chosen", "{0} choisies"),
	OPTIONS_TITLE("Options", "Options"),
	OPTIONS_HELP("LuckPerms, other versions of Minecraft, account checks and skins, Distant Horizons.",
			"LuckPerms, autres versions de Minecraft, vérification des comptes et skins, Distant Horizons."),
	ADD_LUCKPERMS("LuckPerms: choose who can do what", "LuckPerms : choisir qui a droit à quoi"),
	ADD_VERSIONS("Accept other Minecraft versions", "Accepter d'autres versions de Minecraft"),
	HOST_OFFLINE("Your game runs with an offline account, and this server checks accounts: it will refuse you. Choose your Microsoft account in your launcher, or see Options.",
			"Ton jeu est lancé avec un compte hors ligne, et ce serveur vérifie les comptes : il te refusera. Choisis ton compte Microsoft dans ton lanceur, ou va voir Options."),
	ADD_SKINS("Don't check accounts, and restore skins", "Ne pas vérifier les comptes, et rendre les skins"),
	SKINS_HELP("Not advised: anyone let in can take someone else's name, even an admin's. Your players must have bought Minecraft in any case. Keep \"Ask before letting in\" on.",
			"Déconseillé : quelqu'un que tu laisses entrer peut prendre le pseudo d'un autre, même celui d'un admin. Tes joueurs doivent de toute façon avoir acheté Minecraft. Garde « Demander avant de laisser entrer »."),
	ADD_HORIZONS("Distant Horizons: see far away", "Distant Horizons : voir très loin"),
	HORIZONS_HELP("Also prepares the map ahead of time (\"More...\", \"Prepare the map\"), instead of Chunky.",
			"Prépare aussi la carte d'avance (« Plus... », « Préparer la carte »), à la place de Chunky."),
	HORIZONS_PLUGIN_HELP("Sends far landscapes to players who have this mod.", "Envoie les paysages lointains aux joueurs qui ont ce mod."),
	MEMORY_USE("It takes up to {0} of memory on top of the game.", "Il prendra jusqu'à {0} de mémoire en plus du jeu."),
	CREATE("Create", "Créer"),
	CREATE_HELP("You can then change many settings, like the difficulty, before its first start. Game rules are changed once it is running.",
			"Tu pourras ensuite changer beaucoup de réglages, comme la difficulté, avant son premier démarrage. Les règles du jeu, elles, se changent une fois le serveur en marche."),
	CHOOSE_TYPE_FIRST("Choose the type of server first.", "Choisis d'abord le type de serveur."),
	CHOOSE_WORLD_FIRST("Choose the world to copy first.", "Choisis d'abord le monde à copier."),
	MODDED("Your mods add content ({0}). Choose a type that keeps them, or plugins without them.",
			"Tes mods ajoutent du contenu ({0}). Choisis un type qui les garde, ou des plugins sans eux."),
	NO_PLUGINS_YET("No plugin server exists for Minecraft {0} yet. Choose another type.", "Aucun serveur à plugins n'existe encore pour Minecraft {0}. Choisis un autre type."),
	REFUSED_FOLDER("Plugin servers refuse the characters \"!\" and \"+\" in a folder's path, and your game's has one. Rename that folder, or choose a type without plugins.",
			"Les serveurs à plugins refusent « ! » et « + » dans le chemin d'un dossier, et celui de ton jeu en a un. Renomme ce dossier, ou prends un type sans plugins."),

	TYPE_TITLE("Type of server", "Type de serveur"),
	KIND_PLUGINS("Plugins", "Plugins"),
	KIND_MODS("Mods", "Mods"),
	KIND_BOTH("Mods and plugins", "Mods et plugins"),
	KIND_NOTHING("Nothing more", "Sans rien"),
	ABOUT_PLUGINS("Plugins only. Your friends have nothing more to install.", "Des plugins seulement. Tes amis n'ont rien à installer de plus."),
	ABOUT_MODS("Your mods, without plugins. Your friends need the same mods.", "Tes mods, sans plugins. Tes amis ont besoin des mêmes mods."),
	ABOUT_BOTH("Both together. Handy, but less stable.", "Les deux ensemble. Pratique, mais moins stable."),
	ABOUT_NOTHING("Mojang's server, without mods or plugins.", "Le serveur de Mojang, sans mods ni plugins."),
	BEST("Best for you.", "Conseillé pour toi."),
	TRIAL("Still being tested for your version.", "Encore en essai pour ta version."),
	MADE_BY("{0}, by {1}. License: {2}.", "{0}, par {1}. Licence : {2}."),
	HAVE_FILE("I have a .jar file", "J'ai un fichier .jar"),
	HAVE_FILE_HELP("For a server you already downloaded. Portcraft copies it, your file doesn't move.",
			"Pour un serveur que tu as déjà téléchargé. Portcraft le copie, ton fichier ne bouge pas."),
	FILE_TITLE("The server's .jar file", "Le fichier .jar du serveur"),
	FILE_HELP("Choose the file you downloaded. Only trust the ones from an official page.",
			"Choisis le fichier que tu as téléchargé. Ne te fie qu'à ceux d'une page officielle."),
	FILE_READING("Reading the file...", "Lecture du fichier..."),
	FILE_NOT_A_SERVER("This file isn't a Minecraft server. Choose another file, or another type.",
			"Ce fichier n'est pas un serveur Minecraft. Choisis un autre fichier, ou un autre type."),
	FILE_NOT_ENOUGH("This file isn't enough: it's an installer, or a piece of a server that is already installed. For Fabric or NeoForge, choose the \"Mods\" type. If you already have a whole server, add its folder in \"My servers\".",
			"Ce fichier ne suffit pas : c'est un installateur, ou un morceau d'un serveur déjà installé. Pour Fabric ou NeoForge, choisis le type « Mods ». Si tu as déjà un serveur entier, ajoute son dossier dans « Mes serveurs »."),
	WRONG_VERSION("This server is for Minecraft {0} and you play {1}: you couldn't join it. Take the file for your version.",
			"Ce serveur est fait pour Minecraft {0} et tu joues en {1} : tu ne pourrais pas y entrer. Prends le fichier de ta version."),

	BOTH_INTRO("It often works, not always: plugin authors don't help with these servers. The first start downloads files.",
			"Ça marche souvent, pas toujours : les auteurs de plugins n'aident pas sur ces serveurs. Le premier démarrage télécharge des fichiers."),
	BOTH_BY_HAND("Portcraft can't download them for you. Take the file on the official page, then come back here.",
			"Portcraft ne peut pas les télécharger pour toi. Prends le fichier sur la page officielle, puis reviens ici."),
	BOTH_NONE("No server of this kind is reliable for Minecraft {0} yet. Choose plugins only, or mods only.",
			"Aucun serveur de ce genre n'est encore fiable pour Minecraft {0}. Choisis les plugins seuls, ou les mods seuls."),
	OPEN_PAGE("Open the page", "Ouvrir la page"),
	RISKY("Risky.", "Risqué."),

	WORLD_TITLE("Which world?", "Quel monde ?"),
	WORLD_INTRO("Your original world doesn't change: the server plays on a copy. Both then go their own way, and you can copy the server's back to single-player from its page.",
			"Ton monde d'origine ne change pas : le serveur joue sur une copie. Les deux avancent ensuite séparément, et tu peux recopier celui du serveur en solo depuis sa fiche."),
	WORLD_READING("Reading your worlds...", "Lecture de tes mondes..."),
	NO_WORLD("You have no single-player world yet.", "Tu n'as pas encore de monde solo."),
	WORLDS_UNREADABLE("Your worlds couldn't be read.", "Tes mondes n'ont pas pu être lus."),
	BRAND_NEW("A new world", "Un monde neuf"),
	WORLD_OPEN("This world is open. Close it first.", "Ce monde est ouvert. Ferme-le d'abord."),
	WORLD_NEWER("This world was last played in a newer version of Minecraft than yours.",
			"Ce monde a été joué dans une version de Minecraft plus récente que la tienne."),
	WORLD_OLD("This world is too old. Open it once in single-player first.", "Ce monde est trop ancien. Ouvre-le d'abord une fois en solo."),
	WORLD_DAMAGED("Minecraft can't read this world.", "Minecraft n'arrive pas à lire ce monde."),

	MODS_TITLE("Mods for the server", "Les mods du serveur"),
	MODS_BEFORE("Portcraft will sort your mods: some only serve your own game, and would keep the server from starting.",
			"Portcraft va trier tes mods : certains ne servent qu'à ton jeu, et empêcheraient le serveur de démarrer."),
	MODS_SENT("To recognize them, it sends their fingerprint (a short code, not the files) to modrinth.com, which also sees your IP address, like any website.",
			"Pour les reconnaître, il envoie leur empreinte (un petit code, pas les fichiers) à modrinth.com, qui voit aussi ton adresse IP, comme tout site."),
	MODS_SORTING("Sorting your mods", "Tri de tes mods"),
	MODS_INTRO("Copied: {0} of {1}. In yellow, Portcraft isn't sure: if in doubt, leave as is.",
			"Copiés : {0} sur {1}. En jaune, Portcraft n'est pas sûr : dans le doute, laisse ainsi."),
	MOD_COPIED("Copied", "Copié"),
	MOD_LEFT("Not copied", "Non copié"),
	MOD_NEEDED("The server needs it.", "Le serveur en a besoin."),
	MOD_CLIENT("It only serves your own game.", "Il ne sert qu'à ton jeu à toi."),
	MOD_UNSURE("Nothing says whether the server needs it.", "Rien ne dit si le serveur en a besoin."),
	MODS_UNREAD("Your mods couldn't be read: none is copied. Add them from the server's page BEFORE its first start.",
			"Tes mods n'ont pas pu être lus : aucun n'est copié. Ajoute-les depuis la fiche du serveur AVANT son premier démarrage."),
	MODS_FIRST("These mods aren't copied: {0}. Add them from the server's page BEFORE its first start.",
			"Ces mods ne sont pas copiés : {0}. Ajoute-les depuis la fiche du serveur AVANT son premier démarrage."),
	MODS_FIRST_WORLD("Otherwise, what they add disappears for good from the copy of your world.",
			"Sinon, ce qu'ils ajoutent disparaîtra pour de bon de la copie de ton monde."),
	CONTINUE("Continue", "Continuer"),

	LOSS_TITLE("Your mods stay out", "Tes mods n'y seront pas"),
	LOSS("Your mods add content: {0}. This type of server doesn't know it: in the copy of your world, those blocks, items and creatures will disappear for good.",
			"Tes mods ajoutent du contenu : {0}. Ce type de serveur ne le connaît pas : dans la copie de ton monde, ces blocs, objets et créatures disparaîtront pour de bon."),
	LOSS_LEFT("Your world may contain blocks, items or creatures from these mods, and they won't be on the server: {0}. If it starts without them, all of that disappears for good from the copy of your world. Add them BEFORE its first start.",
			"Ton monde contient peut-être des blocs, objets ou créatures de ces mods, et ils ne seront pas sur le serveur : {0}. S'il démarre sans eux, tout cela disparaîtra pour de bon de la copie de ton monde. Ajoute-les AVANT son premier démarrage."),
	LOSS_SAFE("Your original world isn't touched.", "Ton monde d'origine, lui, n'est pas touché."),
	LOSS_ANYWAY("Continue without them", "Continuer sans eux"),
	REVIEW_MODS("Review my mods", "Revoir mes mods"),
	OTHER_TYPE("Choose another type", "Choisir un autre type"),

	READY_TITLE("Before creating", "Avant de créer"),
	READY_INTRO("Portcraft is about to download this. Neither Portcraft nor Mojang made it.",
			"Portcraft va télécharger ceci. Ni Portcraft ni Mojang ne l'ont fait."),
	READY_MOJANG("Portcraft is about to download Mojang's server, from Mojang.", "Portcraft va télécharger le serveur de Mojang, chez Mojang."),
	READY_OWN("The server is copied from your file \"{0}\". Portcraft neither made it nor checked it.",
			"Le serveur est copié depuis ton fichier « {0} ». Portcraft ne l'a ni fait ni vérifié."),
	READY_OWN_VERSION("It is for Minecraft {0}.", "Il est prévu pour Minecraft {0}."),
	READY_OWN_NO_VERSION("It doesn't say which version of Minecraft it is for.", "Il ne dit pas pour quelle version de Minecraft il est fait."),
	READY_OWN_UNKNOWN("{0}: Portcraft doesn't know who makes it, nor its license.", "{0} : Portcraft ne sait pas qui le fait, ni sous quelle licence."),
	READY_MINECRAFT("Minecraft's own server comes from Mojang.", "Le serveur de Minecraft, lui, vient de Mojang."),
	READY_AGREEMENT("Its agreement is on the next screen.", "Son contrat est à l'écran suivant."),
	READY_STATISTICS("The usage statistics that these servers usually send (bStats) are turned off.",
			"Les statistiques d'usage que ces serveurs envoient d'habitude (bStats) sont coupées."),
	READY_CONTENT("What your mods add ({0}) won't exist on this server, and your game may refuse to join it with them.",
			"Ce que tes mods ajoutent ({0}) n'existera pas sur ce serveur, et ton jeu peut refuser d'y entrer avec eux."),
	PAGE("Its page", "Sa page"),

	CREATING("Creating {0}", "Création de {0}"),
	CREATED("Your server is ready", "Ton serveur est prêt"),
	WITHOUT_LUCKPERMS("Only LuckPerms is missing. You can install it later from the server's page.",
			"Il ne manque que LuckPerms. Tu pourras l'installer plus tard depuis la fiche du serveur."),
	LUCKPERMS_EARLY("LuckPerms is installed. Its author hasn't announced it for Minecraft {0} yet, only for the version just before: it probably works.",
			"LuckPerms est installé. Son auteur ne l'annonce pas encore pour Minecraft {0}, seulement pour la version juste avant : il marche sans doute."),
	WITHOUT_VERSIONS("Only friends on the same version can join for now. You can add the others later: server's page, \"More...\", \"Other versions\".",
			"Pour l'instant, seuls les amis dans la même version peuvent entrer. Pour les autres, plus tard : fiche du serveur, « Plus... », « Autres versions »."),
	WITHOUT_SKINS("Only the skins are missing: offline accounts can join, but look like the default characters. You can add them later from the server's page.",
			"Il ne manque que les skins : les comptes hors ligne peuvent entrer, avec l'apparence d'origine. Tu pourras les ajouter plus tard depuis la fiche du serveur."),
	WITHOUT_HORIZONS("Only Distant Horizons is missing. You can install it later from the server's page.",
			"Il ne manque que Distant Horizons. Tu pourras l'installer plus tard depuis la fiche du serveur."),
	SEE_SERVER("See my server", "Voir mon serveur"),

	WITH_PLUGINS("With plugins", "Avec des plugins"),
	WITH_PLUGINS_HELP("Turns a copy of your survival into a server that takes plugins.", "Fait d'une copie de ta survie un serveur qui accepte des plugins."),
	PLUGINS_WHAT("Plugins add homes, land protection, teleports, rights... Your friends have nothing to install, even if your survival started long ago.",
			"Les plugins ajoutent des maisons, des protections, des téléportations, des droits... Tes amis n'ont rien à installer, même si ta survie a commencé il y a longtemps."),
	PLUGINS_COST("The world then runs in a separate program, the server. It takes about {0} of memory on top of the game, and its first start is longer.",
			"Le monde tourne alors dans un programme à part, le serveur. Il prend environ {0} de mémoire en plus du jeu, et son premier démarrage est plus long."),
	PLUGINS_SAFE("It works on a copy: your survival doesn't change, and you can come back to single-player.",
			"Il travaille sur une copie : ta survie ne change pas, et tu peux revenir en solo."),
	CHOOSE_SURVIVAL("Choose my survival", "Choisir ma survie");

	private static final int NAMES_SHOWN = 3;

	private final String english;
	private final String french;

	SetupText(String english, String french) {
		this.english = english;
		this.french = french;
	}

	MutableComponent get(Object... values) {
		return Text.pick(english, french, values);
	}

	static SetupText nameOf(ServerKind kind) {
		return switch (kind) {
			case PLUGINS -> KIND_PLUGINS;
			case MODS -> KIND_MODS;
			case HYBRID -> KIND_BOTH;
			case VANILLA -> KIND_NOTHING;
		};
	}

	/** Pourquoi un fichier choisi dans l'assistant ne convient pas. Ailleurs, le joueur peut aussi choisir un dossier : voir {@link ServerText}. */
	static MutableComponent refused(ServerException.Reason reason) {
		return switch (reason) {
			case NOT_A_SERVER -> FILE_NOT_A_SERVER.get();
			case INSTALLER, SEVERAL_SERVERS -> FILE_NOT_ENOUGH.get();
			default -> ServerText.of(reason).get();
		};
	}

	static SetupText about(ServerKind kind) {
		return switch (kind) {
			case PLUGINS -> ABOUT_PLUGINS;
			case MODS -> ABOUT_MODS;
			case HYBRID -> ABOUT_BOTH;
			case VANILLA -> ABOUT_NOTHING;
		};
	}

	/** « create, farmersdelight, supplementaries et 4 autres ». */
	static String list(List<String> names) {
		String shown = String.join(", ", names.stream().limit(NAMES_SHOWN).map(Text::safe).toList());
		int more = names.size() - NAMES_SHOWN;
		return more <= 0 ? shown : shown + (Text.french() ? " et " + more + " de plus" : " and " + more + " more");
	}

	static String date(long milliseconds) {
		return DateTimeFormatter.ofPattern(Text.french() ? "dd/MM/yyyy" : "yyyy-MM-dd").format(Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault()));
	}

	/** Une taille sur le disque : « 340 Mo », « 1,2 Go ». */
	static String size(long bytes) {
		Locale language = Text.french() ? Locale.FRENCH : Locale.ENGLISH;
		double megabytes = bytes / (1024.0 * 1024.0);
		if (megabytes < 1000) return String.format(language, "%.0f", Math.max(1, megabytes)) + (Text.french() ? " Mo" : " MB");
		return String.format(language, "%.1f", megabytes / 1024) + (Text.french() ? " Go" : " GB");
	}
}
