package portcraft.client;

import java.util.Locale;

import net.minecraft.network.chat.MutableComponent;
import portcraft.server.Modrinth;
import portcraft.server.Modrinth.Project;
import portcraft.server.Property;

/** Les textes sur les plugins et les mods d'un serveur. Voir {@link Text}. */
enum AddonText {
	PLUGINS_OF("Plugins of {0}", "Plugins de {0}"),
	MODS_OF("Mods of {0}", "Mods de {0}"),
	NO_PLUGIN("No plugin yet.", "Aucun plugin pour l'instant."),
	NO_MOD("No mod yet.", "Aucun mod pour l'instant."),
	BY("By {0}", "Par {0}"),
	FILE("File: {0}", "Fichier : {0}"),
	ENABLE("Enable", "Activer"),
	DISABLE("Disable", "Désactiver"),
	ENABLE_HELP("It will be used again at the next start.", "Il resservira au prochain démarrage."),
	DISABLE_HELP("The server will ignore it. The file and its settings stay.", "Le serveur l'ignorera. Le fichier et ses réglages restent là."),
	REMOVE("Remove", "Retirer"),
	REMOVE_ASK("Remove {0}?", "Retirer {0} ?"),
	REMOVE_ASK_HELP("The file goes to the \"portcraft-corbeille\" folder, inside the server's folder: you can put it back. Its settings stay.",
			"Le fichier va dans le dossier « portcraft-corbeille », dans celui du serveur : tu pourras le remettre. Ses réglages restent là."),
	LOCKED("The server is using this file. Stop the server first.", "Le serveur utilise ce fichier. Arrête d'abord le serveur."),
	ADDED("Added: {0}", "Ajouté : {0}"),
	ADDED_MORE("Added: {0}, and {1} more", "Ajouté : {0}, et {1} de plus"),

	FIND_PLUGINS("Find plugins", "Chercher des plugins"),
	FIND_MODS("Find mods", "Chercher des mods"),
	FIND_HELP("In the catalog of modrinth.com. What you type there is sent to that site.",
			"Dans le catalogue de modrinth.com. Ce que tu y tapes est envoyé à ce site."),
	ADD_FILE("Add a file", "Ajouter un fichier"),
	ADD_FILE_HELP("You can also drop one or more .jar files on this window. Only add what you trust: it's a program that runs on your PC.",
			"Tu peux aussi déposer un ou plusieurs fichiers .jar sur cette fenêtre. N'ajoute que ce en quoi tu as confiance : c'est un programme qui tourne sur ton PC."),
	PICK_PLUGIN("Choose the plugin's .jar file. Only add what you trust: it's a program that runs on your PC.",
			"Choisis le fichier .jar du plugin. N'ajoute que ce en quoi tu as confiance : c'est un programme qui tourne sur ton PC."),
	PICK_MOD("Choose the mod's .jar file. Only add what you trust: it's a program that runs on your PC.",
			"Choisis le fichier .jar du mod. N'ajoute que ce en quoi tu as confiance : c'est un programme qui tourne sur ton PC."),
	ADDING("Adding files", "Ajout des fichiers"),
	NOT_ADDED("{0} wasn't added. {1}", "{0} n'a pas été ajouté. {1}"),
	MODS_NOTE("Mods that add items, blocks or creatures must also be installed by each friend.",
			"Les mods qui ajoutent des objets, des blocs ou des créatures doivent aussi être installés chez chaque ami."),

	RUNNING("The server is running: a change counts after a restart.", "Le serveur tourne : un changement compte après un redémarrage."),
	OUTDATED("Restart the server to apply your changes.", "Redémarre le serveur pour appliquer tes changements."),
	RESTART("Restart", "Redémarrer"),
	RESTART_HELP("Saves the world, stops the server, starts it again, then lets you in.",
			"Enregistre le monde, arrête le serveur, le relance, puis t'y fait entrer."),
	RESTART_PLAYING("You are playing on this server: leave the game first.", "Tu joues sur ce serveur : quitte d'abord la partie."),
	RESTART_WAIT("Wait until the server has finished starting or stopping.", "Attends que le serveur ait fini de démarrer ou de s'arrêter."),
	RESTART_ASK("Restart the server?", "Redémarrer le serveur ?"),
	RESTART_ASK_HELP("Everyone playing on it will be disconnected. If you share it, the invite stops working: you will have to share it again.",
			"Tous ceux qui y jouent seront déconnectés. Si tu le partages, l'invitation ne marchera plus : il faudra le partager de nouveau."),

	LUCKPERMS_OFFER("LuckPerms: choose what each player is allowed to do.", "LuckPerms : choisis ce que chaque joueur a le droit de faire."),
	LUCKPERMS_INSTALL("Install LuckPerms", "Installer LuckPerms"),
	LUCKPERMS_INSTALL_HELP("Free, by Luck (MIT license), downloaded from modrinth.com. Its \"/lp editor\" command sends the list of players and rights to the LuckPerms site.",
			"Gratuit, fait par Luck (licence MIT), téléchargé sur modrinth.com. Sa commande « /lp editor » envoie la liste des joueurs et des droits au site de LuckPerms."),
	LUCKPERMS_HERE("LuckPerms sets what each player is allowed to do.", "LuckPerms règle ce que chaque joueur a le droit de faire."),
	LUCKPERMS_USE("How to use it", "Mode d'emploi"),
	LUCKPERMS_TITLE("LuckPerms: two useful commands", "LuckPerms : deux commandes utiles"),
	LUCKPERMS_EDITOR("/lp editor\nOpens a web page where you set everything with the mouse.", "/lp editor\nOuvre une page web où tout se règle à la souris."),
	LUCKPERMS_USER("/lp user <name> permission set <permission> true\nGives one permission to one player.",
			"/lp user <pseudo> permission set <permission> true\nDonne une permission à un joueur."),
	LUCKPERMS_SENDS("\"/lp editor\" sends the list of players and their rights to the LuckPerms site. Don't share the page's link: whoever has it can read them.",
			"« /lp editor » envoie la liste des joueurs et de leurs droits au site de LuckPerms. Ne partage pas le lien de la page : qui l'a peut les lire."),
	LUCKPERMS_OWNER_HELP("Makes you an operator and lets you use the /lp commands.", "Te rend opérateur et t'autorise les commandes /lp."),
	LUCKPERMS_START("Start the server first, or restart it if you have just installed LuckPerms.",
			"Démarre d'abord le serveur, ou redémarre-le si tu viens d'installer LuckPerms."),

	PLUGINS_FOUND("Plugins found on Modrinth", "Plugins trouvés sur Modrinth"),
	MODS_FOUND("Mods found on Modrinth", "Mods trouvés sur Modrinth"),
	SEARCH_FIELD("Name or keyword", "Nom ou mot-clé"),
	SEARCH("Search", "Chercher"),
	SEARCHING("Searching...", "Recherche..."),
	IDEAS("Ideas for playing with friends:", "Idées pour jouer entre amis :"),
	MOST_DOWNLOADED("The most downloaded:", "Les plus téléchargés :"),
	ONE_RESULT("1 result", "1 résultat"),
	RESULTS("{0} results", "{0} résultats"),
	NOTHING_FOUND("Nothing found for Minecraft {0}. Try another word.", "Rien trouvé pour Minecraft {0}. Essaie un autre mot."),
	NOT_IN_CATALOG("The catalog has nothing for this kind of server. Add a file yourself instead.",
			"Le catalogue n'a rien pour ce type de serveur. Ajoute plutôt un fichier toi-même."),
	INSTALLED_MARK("installed", "installé"),

	ABOUT("By {0}. License: {1}. {2} downloads.", "Par {0}. Licence : {1}. {2} téléchargements."),
	/** Quand le catalogue n'a pas répondu. */
	ABOUT_OFFLINE("License: {0}.", "Licence : {0}."),
	LICENSE_UNKNOWN("not stated", "non précisée"),
	TRUST_PLUGIN("A plugin is a program that runs on your PC: only install what you trust.",
			"Un plugin est un programme qui tourne sur ton PC : n'installe que ce en quoi tu as confiance."),
	TRUST_MOD("A mod is a program that runs on your PC: only install what you trust.",
			"Un mod est un programme qui tourne sur ton PC : n'installe que ce en quoi tu as confiance."),
	INSTALL("Install", "Installer"),
	INSTALL_HELP("Also downloads what it can't work without.", "Télécharge aussi ce dont il ne peut pas se passer."),
	UPDATE("Update", "Mettre à jour"),
	UPDATE_HELP("Already installed. The newest version for this server will replace it.", "Déjà installé. La version la plus récente pour ce serveur le remplacera."),
	SEE_PAGE("See the page", "Voir la page"),
	SEE_PAGE_HELP("Opens modrinth.com in your browser.", "Ouvre modrinth.com dans ton navigateur."),
	INSTALLING("Installing {0}", "Installation de {0}"),

	REMARKS("Good to know", "À savoir"),
	UP_TO_DATE("{0} is already up to date.", "{0} est déjà à jour."),
	MISSING_PLUGINS("Something is missing, and Portcraft couldn't find it: {0}. Add it yourself, or the plugin will stay off.",
			"Il manque quelque chose que Portcraft n'a pas trouvé : {0}. Ajoute-le toi-même, sinon le plugin restera éteint."),
	MISSING_MODS("Something is missing, and Portcraft couldn't find it: {0}. Add it yourself, or the server may not start.",
			"Il manque quelque chose que Portcraft n'a pas trouvé : {0}. Ajoute-le toi-même, sinon le serveur peut ne pas démarrer."),
	NOT_DECLARED_PLUGIN("The author hasn't announced it for Minecraft {0} yet, only for the version just before. It probably works.",
			"L'auteur ne l'annonce pas encore pour Minecraft {0}, seulement pour la version juste avant. Il marche sans doute."),
	NOT_DECLARED_MOD("The author hasn't announced it for Minecraft {0} yet, only for the version just before. It may keep the server from starting: if so, open the list of mods and click \"Remove\".",
			"L'auteur ne l'annonce pas encore pour Minecraft {0}, seulement pour la version juste avant. Il peut empêcher le serveur de démarrer : dans ce cas, ouvre la liste des mods et clique sur « Retirer »."),
	NOT_STABLE("Only a trial version exists for now: it may have bugs.", "Il n'existe pour l'instant qu'en version d'essai : elle peut avoir des défauts."),

	RELAY_TITLE("{0} and Portcraft's relay", "{0} et le relais de Portcraft"),
	RELAY_SIGN("{0} can kick or ban your friends without reason. Click to see what to change.",
			"{0} peut expulser ou bannir tes amis sans raison. Clique pour voir quoi changer."),
	RELAY_WHY("Through the relay, all your friends have the same address, 127.0.0.1. {0} takes them for one person with several accounts, and can kick or ban them.",
			"Par le relais, tous tes amis ont la même adresse, 127.0.0.1. {0} les prend pour une seule personne qui a plusieurs comptes, et peut les expulser ou les bannir."),
	RELAY_FIX("In the \"plugins\" folder, open GriefPreventionData/config.yml. Set MaxPlayersPerIpAddress to 0 and SmartBan to false, then restart the server. This file appears the first time the server starts.",
			"Dans le dossier « plugins », ouvre GriefPreventionData/config.yml. Mets MaxPlayersPerIpAddress à 0 et SmartBan à false, puis redémarre le serveur. Ce fichier apparaît au premier démarrage du serveur."),
	TWICE_TITLE("{0} is here twice", "{0} est là deux fois"),
	TWICE_SIGN("Two files hold {0}. Click to know more.", "Deux fichiers contiennent {0}. Clique pour en savoir plus."),
	TWICE_WHY("The server will only load one of them, or refuse to start. Disable or remove the older one.",
			"Le serveur n'en chargera qu'un, ou refusera de démarrer. Désactive ou retire le plus ancien.");

	private final String english;
	private final String french;

	AddonText(String english, String french) {
		this.english = english;
		this.french = french;
	}

	MutableComponent get(Object... values) {
		return Text.pick(english, french, values);
	}

	/** Un texte venu d'Internet ou d'un fichier : sur une ligne, sans codes de couleur, et de longueur bornée. */
	static String clean(String text, int most) {
		String clean = text.replaceAll("\\s+", " ").replaceAll("[\\p{C}§]", "").strip();
		return clean.length() <= most ? clean : clean.substring(0, most - 3).strip() + "...";
	}

	/** Un nombre arrondi et court : « 31 k », « 1,2 M ». */
	static String count(long number) {
		if (number < 1_000) return String.valueOf(number);
		if (number < 1_000_000) return number / 1_000 + " k";
		return String.format(Text.french() ? Locale.FRENCH : Locale.ENGLISH, "%.1f M", number / 1e6);
	}

	/** Ce que fait ce projet : la phrase de Portcraft s'il en a une, sinon celle de l'auteur, souvent en anglais. */
	static String describe(Project project) {
		Property.Words words = Modrinth.phrase(project);
		return words == null ? clean(project.description(), 160) : Text.french() ? words.french() : words.english();
	}

	/** Modrinth fait précéder de « LicenseRef- » le nom d'une licence peu courante. */
	static String license(Project project) {
		String name = clean(project.license().replace("LicenseRef-", ""), 32);
		return name.isEmpty() ? LICENSE_UNKNOWN.get().getString() : name;
	}
}
