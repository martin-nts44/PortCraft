package portcraft.client;

import java.util.Locale;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.MutableComponent;
import portcraft.server.Memory;
import portcraft.server.Memory.Advice;
import portcraft.server.Progress;
import portcraft.server.RunningServer.Phase;
import portcraft.server.SavedServer;
import portcraft.server.ServerException;
import portcraft.server.ServerKind;

/** Les textes sur les serveurs du joueur. Voir {@link Text}. */
enum ServerText {
	MY_SERVERS("My servers", "Mes serveurs"),
	MY_SERVERS_HELP("Start your own Minecraft server without leaving the game", "Lance ton propre serveur Minecraft sans quitter le jeu"),
	NO_SERVER("Here you start a real Minecraft server on this PC in one click: your own, or a new one.",
			"Ici, tu lances d'un clic un vrai serveur Minecraft sur ce PC : le tien, ou un neuf."),
	NOT_A_WORLD("Unlike a single-player world, it can take plugins, and your friends can keep playing when you leave it, as long as your game stays open.",
			"Contrairement à un monde solo, il accepte des plugins, et tes amis peuvent y rester quand tu en sors, tant que ton jeu reste ouvert."),
	DROP_HINT("You can also drop a folder or a .jar file onto this window.", "Tu peux aussi déposer un dossier ou un fichier .jar sur cette fenêtre."),
	ADD_SERVER("Add my server", "Ajouter mon serveur"),
	ADD_HELP("Choose your server's folder, or the .jar file that starts it. Nothing in it changes.",
			"Choisis le dossier de ton serveur, ou le fichier .jar qui le lance. Rien n'y est modifié."),
	READING_SERVER("Reading the server", "Lecture du serveur"),
	CREATE_SERVER("Create a server", "Créer un serveur"),
	LIST_DAMAGED("Your server list was damaged", "Ta liste de serveurs était abîmée"),
	LIST_DAMAGED_HELP("Your server list was damaged. It is kept in {0}, and this one starts empty. Add your servers again: their folders haven't changed.",
			"Ta liste de serveurs était abîmée. Elle est gardée dans {0}, et celle-ci repart vide. Ajoute de nouveau tes serveurs : leurs dossiers n'ont pas changé."),
	LOOSE_JAR("\"{0}\" is in \"{1}\", which isn't a server's folder. A server creates many files around it, so Portcraft will copy it into a folder of its own. Your file doesn't move.",
			"« {0} » est dans « {1} », qui n'est pas le dossier d'un serveur. Un serveur crée beaucoup de fichiers autour de lui : Portcraft va donc le copier dans un dossier à lui. Ton fichier ne bouge pas."),
	LOOSE_COPY("Continue", "Continuer"),
	LOOSE_KEEP("Use this folder anyway", "Garder quand même ce dossier"),
	LIST_NOT_SAVED("The server list couldn't be saved", "La liste n'a pas pu être enregistrée"),

	STATE_STOPPED("stopped", "arrêté"),
	STATE_STARTING("starting", "démarre"),
	STATE_READY("running", "en marche"),
	STATE_STOPPING("stopping", "s'arrête"),
	STATE_FAILED("stopped by an error", "arrêté par une erreur"),

	PLAY("Play", "Jouer"),
	PLAY_HELP("Starts the server, then takes you in.", "Démarre le serveur, puis t'y fait entrer."),
	FOLLOW("Follow", "Suivre"),
	ALREADY_IN("You're already playing on it.", "Tu y joues déjà."),
	LEAVE_GAME_FIRST("Leave your current game first.", "Quitte d'abord ta partie en cours."),
	STOP_SERVER("Stop", "Arrêter"),
	FORCE_STOP("Force it to stop", "Forcer l'arrêt"),
	NOT_RUNNING("The server isn't running.", "Le serveur ne tourne pas."),
	BEING_STOPPED("It is saving its world.", "Il enregistre son monde."),
	STOP_TITLE("Stop the server?", "Arrêter le serveur ?"),
	STOP_ONE("1 friend is playing on it. The world is saved, then they are disconnected.",
			"1 ami y joue. Le monde est enregistré, puis il est déconnecté."),
	STOP_MANY("{0} friends are playing on it. The world is saved, then they are disconnected.",
			"{0} amis y jouent. Le monde est enregistré, puis ils sont déconnectés."),
	FORCE_ASK("The server is taking a long time to stop. If you force it, whatever it hasn't saved yet is lost.",
			"Le serveur met longtemps à s'arrêter. Si tu forces, ce qu'il n'a pas encore enregistré est perdu."),
	STOPS_WITH_GAME("When you close the game, the server saves its world and stops by itself.",
			"Quand tu fermes le jeu, le serveur enregistre son monde et s'arrête tout seul."),
	OTHER_VERSION("This server runs Minecraft {0} and you play {1}: you probably won't be able to join it.",
			"Ce serveur est en Minecraft {0} et ton jeu en {1} : tu ne pourras sans doute pas y entrer."),
	OTHER_LOADER("This server uses {0} and your game {1}: the mods of one don't work with the other.",
			"Ce serveur utilise {0} et ton jeu {1} : les mods de l'un ne marchent pas avec l'autre."),
	PLUGINS("Plugins", "Plugins"),
	NO_PLUGINS_HERE("This server doesn't take plugins. To get some and keep your world: \"More...\", \"Copy to single-player\", then \"Create a server\".",
			"Ce serveur ne prend pas de plugins. Pour en avoir en gardant ton monde : « Plus... », « Copier en monde solo », puis « Créer un serveur »."),
	MODS("Mods", "Mods"),
	NO_MODS_HERE("This server doesn't take mods.", "Ce serveur ne prend pas de mods."),
	SETTINGS("Settings", "Réglages"),
	MEMORY_OF("Memory: {0}", "Mémoire : {0}"),
	CONSOLE("Console", "Console"),
	MORE("More...", "Plus..."),
	START_FIRST("Start the server first.", "Démarre d'abord le serveur."),
	STOP_FIRST("Stop the server first.", "Arrête d'abord le serveur."),

	GETTING_READY("Getting ready...", "Préparation..."),
	STARTING("The server is starting...", "Le serveur démarre..."),
	STARTING_AT("The server is starting: {0}%", "Le serveur démarre : {0} %"),
	STARTING_SINCE("{0} s. The first start can take several minutes.", "{0} s. Le premier démarrage peut prendre plusieurs minutes."),
	STARTING_MEMORY("It will take up to {0} of memory, on top of the game's.", "Il prendra jusqu'à {0} de mémoire, en plus de celle du jeu."),
	STARTING_LEAVE("You can leave this screen: you'll be told when the server is ready.",
			"Tu peux quitter cet écran : tu seras prévenu quand le serveur sera prêt."),
	ENTERING("Joining the server...", "Entrée dans le serveur..."),
	READY_ELSEWHERE("The server is ready. Leave your current game to join it.", "Le serveur est prêt. Quitte ta partie en cours pour y entrer."),
	SAVING("The server saves its world, then stops: {0} s", "Le serveur enregistre son monde, puis s'arrête : {0} s"),
	STOPPED("The server is stopped.", "Le serveur est arrêté."),
	SEE_CONSOLE("See the console", "Voir la console"),
	OTHER_RUNNING("\"{0}\" is already running. Only one server runs at a time, to spare this PC's memory.",
			"« {0} » tourne déjà. Un seul serveur marche à la fois, pour ménager la mémoire de ce PC."),
	STOP_OTHER("Stop it, then start this one", "L'arrêter, puis lancer celui-ci"),
	OPEN_OTHER("See that server", "Voir ce serveur"),
	FOLDER_GONE("This server's folder can't be found. If it's on another drive, plug it in.",
			"Le dossier de ce serveur est introuvable. S'il est sur un autre disque, branche-le."),
	FOLDER_REFUSED("This server doesn't start from a folder whose path contains \"!\" or \"+\". Move or rename the folder, then add it again.",
			"Ce serveur ne démarre pas dans un dossier dont le chemin contient « ! » ou « + ». Déplace ou renomme ce dossier, puis ajoute-le de nouveau."),

	NAME_UNREADABLE("The name \"{0}\" has characters that Java can't read on this PC. Rename the file, then add the server again.",
			"Le nom « {0} » contient des caractères que Java ne sait pas lire sur ce PC. Renomme ce fichier, puis ajoute de nouveau le serveur."),
	LEFTOVER_ASK("It has been running since an earlier game, or another open game uses it. If you just closed the game, give it a minute first: if you force it, whatever it hasn't saved yet is lost.",
			"Il tourne depuis une partie précédente, ou un autre jeu ouvert s'en sert. Si tu viens de fermer le jeu, laisse-lui d'abord une minute : si tu forces, ce qu'il n'a pas encore enregistré est perdu."),

	EXPOSED("This server is open to your whole network: someone on the same Wi-Fi can join it without your approval, and your firewall may ask you a question.",
			"Ce serveur est ouvert à tout ton réseau : quelqu'un du même Wi-Fi peut y entrer sans ton accord, et ton pare-feu peut te poser une question."),
	EXPOSED_FRIENDS("The friends you invite with Portcraft don't need that.", "Les amis que tu invites avec Portcraft n'en ont pas besoin."),
	EXPOSED_LIMIT("Limit to this PC", "Limiter à ce PC"),
	EXPOSED_LIMIT_HELP("Suggested. Sets \"server-ip\" to 127.0.0.1 in its settings. The old file is kept next to it.",
			"Conseillé. Met « server-ip » à 127.0.0.1 dans ses réglages. L'ancien fichier est gardé à côté."),
	EXPOSED_LEAVE("Leave it open", "Laisser ouvert"),
	EXPOSED_LEAVE_HELP("If you opened a port on your router on purpose, or if people at home join it directly.",
			"Si tu as ouvert un port exprès sur ta box, ou si des gens de chez toi y entrent directement."),

	MEMORY_SHORT("This PC has {0} of free memory, and this server can take up to {1}.",
			"Ce PC a {0} de mémoire libre, et ce serveur peut en prendre jusqu'à {1}."),
	MEMORY_RISK("If you continue, everything can slow down, and the game or the server can crash. Closing a web browser often helps a lot.",
			"Si tu continues, tout peut ralentir, et le jeu ou le serveur peut planter. Fermer un navigateur aide souvent beaucoup."),
	MEMORY_LOWER("Lower to {0}", "Baisser à {0}"),
	MEMORY_LOWER_HELP("Kept for the next times. You can change it with \"Memory\".", "Gardé pour les prochaines fois. Tu peux le changer avec « Mémoire »."),
	MEMORY_NO_ROOM("Even the minimum, {0}, doesn't fit in the free memory.", "Même le minimum, {0}, ne tient pas dans la mémoire libre."),
	MEMORY_ANYWAY("Continue anyway", "Continuer quand même"),

	MEMORY_TITLE("Server memory", "Mémoire du serveur"),
	MEMORY_ADDED("This memory comes on top of the game's. Counting what Java itself needs, the server will take up to {0}.",
			"Cette mémoire s'ajoute à celle du jeu. Avec ce dont Java a besoin, le serveur prendra jusqu'à {0}."),
	MEMORY_OF_PC("This PC: {0}. Free right now: {1}.", "Ce PC : {0}. Libre en ce moment : {1}."),
	MEMORY_SUGGESTED("Suggested: {0}", "Conseillé : {0}"),
	MEMORY_FINE("That suits this server.", "Ça convient à ce serveur."),
	MEMORY_LOW("That's little for this kind of server: {0} would be better.", "C'est peu pour ce type de serveur : {0} seraient mieux."),
	MEMORY_TIGHT("It fits, but almost all of this PC's memory goes into it. Close other programs.",
			"Ça tient, mais presque toute la mémoire du PC y passe. Ferme les autres programmes."),
	MEMORY_TOO_MUCH("That's more than the free memory: the PC can slow down a lot, and the server can stop.",
			"C'est plus que la mémoire libre : le PC peut beaucoup ralentir, et le serveur s'arrêter."),
	MEMORY_WHILE_RUNNING("A server is already running and uses part of the memory: stop it to get reliable advice.",
			"Un serveur tourne déjà et occupe une partie de la mémoire : arrête-le pour avoir un conseil fiable."),
	MEMORY_NEXT_START("Takes effect the next time the server starts.", "Prend effet au prochain démarrage du serveur."),

	EULA_TITLE("Minecraft's license agreement", "Le contrat de Minecraft"),
	EULA_INTRO("Before you install or start a server, Minecraft asks you to accept its license agreement (EULA) and Microsoft's privacy statement. You accept them, not Portcraft.",
			"Avant d'installer ou de lancer un serveur, Minecraft demande d'accepter son contrat (CLUF) et la déclaration de confidentialité de Microsoft. C'est toi qui les acceptes, pas Portcraft."),
	EULA_READ("Read the agreement", "Lire le contrat"),
	EULA_PRIVACY("Privacy statement", "Confidentialité"),
	EULA_MINOR("Not an adult yet? Talk about it with a parent first.", "Tu es mineur ? Parles-en d'abord à un parent."),
	EULA_ACCEPT("I accept", "J'accepte"),

	MORE_TITLE("More about this server", "Autres actions"),
	NAME_FIELD("Server name", "Nom du serveur"),
	RENAME("Rename", "Renommer"),
	RENAMED("The server has its new name.", "Le serveur a son nouveau nom."),
	OPEN_FOLDER("Open the folder", "Ouvrir le dossier"),
	BACK_UP("Make a backup", "Copie de secours"),
	BACK_UP_HELP("Keeps a copy of all its worlds, those of plugins included, in the server's \"sauvegardes\" folder. Only the last {0} stay there.",
			"Garde une copie de tous ses mondes, ceux des plugins compris, dans le dossier « sauvegardes » du serveur. Seules les {0} dernières y restent."),
	BACKED_UP("Backup made: {0}. Inside: {1}. Only the last {2} are kept.", "Copie de secours faite : {0}. Dedans : {1}. Seules les {2} dernières sont gardées."),
	TO_SOLO("Copy to single-player", "Copier en monde solo"),
	TO_SOLO_HELP("Copies its world into your single-player worlds. The server keeps its own.",
			"Copie son monde parmi tes mondes solo. Le serveur garde le sien."),
	SOLO_NAME("{0} (server)", "{0} (serveur)"),
	COPIED_TO_SOLO("\"{0}\" is now among your single-player worlds.", "« {0} » est maintenant parmi tes mondes solo."),
	COPIED_WITHOUT("\"{0}\" is now among your single-player worlds, without those added by plugins: {1}",
			"« {0} » est maintenant parmi tes mondes solo, sans ceux ajoutés par des plugins : {1}"),
	SOLO_WITHOUT_MODS("Your game doesn't have these mods of the server: {0}. In the copy, their blocks and items disappear for good as soon as you open it. Install them first to keep everything.",
			"Ton jeu n'a pas ces mods du serveur : {0}. Dans la copie, leurs blocs et leurs objets disparaissent pour de bon dès que tu l'ouvres. Installe-les d'abord pour tout garder."),
	SOLO_ANYWAY("Copy anyway", "Copier quand même"),
	TWO_NETHERS("Two Nethers or two Ends", "Deux Nether ou deux End"),
	TWO_NETHERS_WHY("This server has a part of its world twice. The one it doesn't use is in {0}: what you built before may be there. Which one do you want in the copy? The server keeps both.",
			"Ce serveur a une partie de son monde en double. Celle qu'il n'utilise pas est dans {0} : tes anciennes constructions y sont peut-être. Laquelle veux-tu dans la copie ? Le serveur garde les deux."),
	NETHER_OF_SERVER("The one the server uses", "Celle que le serveur utilise"),
	NETHER_LEFT("The other one", "L'autre"),
	ADDITION_NONE("It doesn't exist for this server.", "Ça n'existe pas pour ce serveur."),
	MAP("Prepare the map", "Préparer la carte"),
	MAP_HELP("Creates the land ahead of time, so that exploring it doesn't slow the game down.",
			"Crée le terrain d'avance, pour que l'explorer ne ralentisse pas le jeu."),
	MAP_WITHOUT("Add the Distant Horizons mod to this server first.", "Ajoute d'abord le mod Distant Horizons à ce serveur."),
	MAP_WHAT("Distant Horizons creates the land around the center of the world and saves it. It can take a long time, and the server works hard meanwhile: best done when nobody plays.",
			"Distant Horizons crée le terrain autour du centre du monde et l'enregistre. Ça peut être long, et le serveur travaille beaucoup pendant ce temps : le mieux est de le faire quand personne ne joue."),
	MAP_LIMIT("Beyond the size you choose, the land is created as players explore, as usual. A big size takes room on the disk.",
			"Au-delà de la taille choisie, le terrain se crée quand on l'explore, comme d'habitude. Une grande taille prend de la place sur le disque."),
	MAP_SIZE("{0} x {0}", "{0} x {0}"),
	MAP_SIZE_HELP("Size in blocks.", "Taille en blocs."),
	MAP_STOP("Stop", "Arrêter"),
	MAP_STARTED("Preparing the map. The server's console shows how far it is.", "La carte se prépare. La console du serveur dit où ça en est."),
	MAP_STOPPED("Preparation stopped. What is done is kept.", "Préparation arrêtée. Ce qui est fait est gardé."),
	OTHERS("Other versions: {0}", "Autres versions : {0}"),
	OTHERS_SHORT("Other versions", "Autres versions"),
	OTHERS_HELP("Let in friends who play another version of Minecraft.", "Laisse entrer des amis qui jouent dans une autre version de Minecraft."),
	OTHERS_TITLE("Other Minecraft versions", "Autres versions de Minecraft"),
	OTHERS_WHAT("Your friends can then join with their own version of Minecraft, even if it isn't yours. They only need Portcraft.",
			"Tes amis peuvent alors entrer avec leur version de Minecraft, même si ce n'est pas la tienne. Il leur faut seulement Portcraft."),
	OTHERS_LIMITS("Everyone on the same version is still best. On an older one, new blocks look like other ones, and there can be bugs. Avoid creative mode: items can get damaged.",
			"Le mieux reste d'avoir tous la même. Avec une version plus ancienne, on voit d'autres blocs à la place des nouveaux, et il peut y avoir des bugs. Évite le mode créatif : des objets peuvent s'abîmer."),
	OTHERS_TOOLS("Portcraft adds {0} (free, GPL 3 license), from Modrinth. ViaVersion also asks its site whether it is up to date.",
			"Portcraft ajoute {0} (gratuits, licence GPL 3), depuis Modrinth. ViaVersion demande aussi à son site s'il est à jour."),
	OTHERS_NAMES("ViaVersion and ViaBackwards", "ViaVersion et ViaBackwards"),
	OTHERS_NAMES_FABRIC("ViaFabric, ViaVersion and ViaBackwards", "ViaFabric, ViaVersion et ViaBackwards"),
	OTHERS_ACCEPTED("Accepted versions: {0}. Best for everyone: {1}.", "Versions acceptées : {0}. Le mieux pour tous : la {1}."),
	OTHERS_RANGE("{0} to {1}", "{0} à {1}"),
	OTHERS_ON("Installed: other versions are accepted.", "Installé : les autres versions sont acceptées."),
	OTHERS_OFF("Not installed: everyone needs the same version.", "Pas installé : tout le monde doit avoir la même version."),
	OTHERS_INSTALL("Install", "Installer"),
	OTHERS_PAGE("Their page", "Leur page"),
	OTHERS_REMOVE_ASK("Your friends will need the same version as you again. The files go to the \"portcraft-corbeille\" folder.",
			"Tes amis devront de nouveau avoir la même version que toi. Les fichiers vont dans le dossier « portcraft-corbeille »."),
	OTHERS_REMOVE_TOO("These mods don't start without them, so they go too: {0}.", "Ces mods ne démarrent pas sans eux et partent donc aussi : {0}."),
	OTHERS_RESTART_SERVER("Restart the server for this change to count.", "Redémarre le serveur pour que ce changement compte."),
	OTHERS_RESTART_GAME("Close and restart Minecraft for this change to count.", "Ferme et relance Minecraft pour que ce changement compte."),
	OTHERS_LOCKED("Windows protects these files while the game is open. Close Minecraft, then take ViaFabric, ViaVersion and ViaBackwards out of the \"mods\" folder.",
			"Windows protège ces fichiers tant que le jeu est ouvert. Ferme Minecraft, puis enlève ViaFabric, ViaVersion et ViaBackwards du dossier « mods »."),
	OTHERS_NOT_CONTENT("Mods that add blocks or items are there: nothing translates them. Everyone needs the same version and the same mods.",
			"Il y a des mods qui ajoutent des blocs ou des objets : rien ne les traduit. Il faut tous la même version et les mêmes mods."),
	OTHERS_NOT_VANILLA("Mojang's server can't do it. A plugin server can.", "Le serveur de Mojang ne sait pas le faire. Un serveur à plugins, si."),
	OTHERS_NOT_SPIGOT("This needs Paper or Purpur, not Spigot.", "Il faut Paper ou Purpur, et non Spigot."),
	OTHERS_NOT_MODS("With mods, this only exists for Fabric, from Minecraft 1.21.11. Otherwise, a plugin server can do it.",
			"Avec des mods, ça n'existe que pour Fabric, à partir de Minecraft 1.21.11. Sinon, un serveur à plugins sait le faire."),
	OTHERS_NOT_SOLO("In a single-player world, this only exists for Fabric, from Minecraft 1.21.11. A plugin server can do it everywhere: it works on a copy of your survival.",
			"Dans un monde solo, ça n'existe que pour Fabric, à partir de Minecraft 1.21.11. Un serveur à plugins sait le faire partout : il travaille sur une copie de ta survie."),
	NO_WORLD_YET("This server has no world yet. Start it once first.", "Ce serveur n'a pas encore de monde. Lance-le une première fois."),
	STATISTICS("Usage statistics: {0}", "Statistiques : {0}"),
	STATISTICS_HELP("This server and its plugins send figures without player names to bstats.org: number of players, version, system, country. They help their authors. No: nothing more goes to bStats from the next start.",
			"Ce serveur et ses plugins envoient à bstats.org des chiffres sans pseudo : nombre de joueurs, version, système, pays. Ça aide leurs auteurs. Non : plus rien n'est envoyé à bStats dès le prochain démarrage."),
	INSTALL_LUCKPERMS("Install LuckPerms", "Installer LuckPerms"),
	LUCKPERMS_HELP("Chooses what each player may do. Free, by Luck (MIT license), downloaded from Modrinth. Its \"/lp editor\" command sends the list of players and rights to its site.",
			"Règle ce que chaque joueur a le droit de faire. Gratuit, fait par Luck (licence MIT), téléchargé sur Modrinth. Sa commande « /lp editor » envoie la liste des joueurs et des droits à son site."),
	LUCKPERMS_NONE("LuckPerms doesn't exist for this server.", "LuckPerms n'existe pas pour ce serveur."),
	VERSION_UNKNOWN("This server's version isn't known yet. Start it once first.", "La version de ce serveur n'est pas encore connue. Lance-le une première fois."),
	ALL_RIGHTS("Give me all rights", "Me donner tous les droits"),
	ALL_RIGHTS_ASK("{0} will be able to use every command on this server, and to manage LuckPerms if it's installed.",
			"{0} pourra utiliser toutes les commandes de ce serveur, et gérer LuckPerms s'il est installé."),
	ALL_RIGHTS_DONE("Sent. The console shows the server's answer.", "C'est envoyé. La console montre la réponse du serveur."),
	ODD_NAME("Your player name has unusual characters, so the server console can't take it.",
			"Ton pseudo contient des caractères inhabituels : la console du serveur ne peut pas le recevoir."),
	REMOVE("Remove from the list", "Retirer de la liste"),
	REMOVE_ASK("\"{0}\" leaves this list, but nothing is deleted. Its files stay here: {1}",
			"« {0} » quitte cette liste, mais rien n'est effacé. Ses fichiers restent ici : {1}"),

	CONSOLE_EMPTY("Nothing yet: this server hasn't been started since you opened the game.",
			"Rien pour l'instant : ce serveur n'a pas été lancé depuis l'ouverture du jeu."),
	CONSOLE_COMMAND("Command, like: say hello", "Commande, par exemple : say bonjour"),
	SEND("Send", "Envoyer"),
	LATEST("Latest", "Dernières"),

	TOLD("[Portcraft] {0}: {1}", "[Portcraft] {0} : {1}"),
	TOLD_READY("Ready: open Portcraft to join it", "Prêt : ouvre Portcraft pour y entrer"),
	TOLD_SAVED("Stopped, and its world is saved", "Arrêté, son monde est enregistré"),
	TOLD_STOPPED("Stopped", "Arrêté"),
	TOLD_FAILED("Stopped by an error", "Arrêté par une erreur"),

	WORKING_LOOKING("One moment...", "Un instant..."),
	WORKING_DOWNLOADING("Downloading {0}", "Téléchargement de {0}"),
	WORKING_INSTALLING("Installing {0}. This can take a few minutes.", "Installation de {0}. Cela peut prendre quelques minutes."),
	WORKING_COPYING("Copying {0}", "Copie de {0}"),

	PICK_PATH("Path of the folder or .jar file", "Chemin du dossier ou du fichier .jar"),
	PICK_OPEN("Open", "Ouvrir"),
	PICK_BAD_PATH("Nothing exists at this path. Copy it again in full.", "Rien n'existe à ce chemin. Recopie-le en entier."),
	PICK_PLACES("Where is it?", "Où se trouve-t-il ?"),
	PICK_READING("Reading the folder...", "Lecture du dossier..."),
	PICK_EMPTY("No folder or .jar file here.", "Aucun dossier ni fichier .jar ici."),
	PICK_UP("Parent folder", "Dossier parent"),
	PICK_THIS_FOLDER("This folder", "Ce dossier"),

	NOT_A_SERVER("This isn't a Minecraft server. Choose the server's folder, or its .jar file.",
			"Ce n'est pas un serveur Minecraft. Choisis le dossier du serveur, ou son fichier .jar."),
	OTHER_JAR("This .jar file isn't of the right kind: the game, a server, a plugin and a mod are four different things.",
			"Ce fichier .jar n'est pas du bon type : le jeu, un serveur, un plugin et un mod sont quatre choses différentes."),
	PROXY("This program links servers together but isn't a server. Choose the server behind it.",
			"Ce programme relie des serveurs entre eux, mais n'en est pas un. Choisis le serveur qui est derrière."),
	INSTALLER("This is an installer, not the server itself. Use \"Create a server\", or install it first, then choose its folder.",
			"C'est un installateur, pas le serveur lui-même. Utilise « Créer un serveur », ou installe-le d'abord puis choisis son dossier."),
	SEVERAL_SERVERS("There are several servers in this folder. Choose the .jar file of the one you want.",
			"Il y a plusieurs serveurs dans ce dossier. Choisis le fichier .jar de celui que tu veux."),
	EULA("Minecraft's license agreement hasn't been accepted for this server yet.", "Le contrat de Minecraft n'est pas encore accepté pour ce serveur."),
	PORT_IN_USE("Another program already uses this server's port. Close it, or change \"server-port\" in the settings.",
			"Un autre programme utilise déjà le port de ce serveur. Ferme-le, ou change « server-port » dans les réglages."),
	MEMORY("The server ran out of memory. Give it more, or close other programs.",
			"Le serveur a manqué de mémoire. Donne-lui-en plus, ou ferme d'autres programmes."),
	JAVA_TOO_OLD("This server needs a newer Java than the one your game uses. Choose a server for your Minecraft version.",
			"Ce serveur demande un Java plus récent que celui de ton jeu. Choisis un serveur prévu pour ta version de Minecraft."),
	GAME_MEMORY("Your game ran out of memory. Restart it, or close other programs, then try again.",
			"Ton jeu a manqué de mémoire. Relance-le ou ferme d'autres programmes, puis réessaie."),
	WORLD_IN_USE("This server's world is already open, or still being saved. Wait a moment, then try again.",
			"Le monde de ce serveur est déjà ouvert, ou en cours d'enregistrement. Attends un instant, puis réessaie."),
	WORLD_TOO_NEW("This world was last played in a newer version of Minecraft than the server's.",
			"Ce monde a été joué dans une version de Minecraft plus récente que celle du serveur."),
	GAME_TOO_OLD("This world was played in a newer version of Minecraft than your game's. Open it with that version.",
			"Ce monde a été joué dans une version de Minecraft plus récente que ton jeu. Ouvre-le avec cette version."),
	WORLD_LINKED("This world contains a link to another folder. Portcraft doesn't follow it, and the copy would be incomplete. Put the real folder in its place, then try again.",
			"Ce monde contient un lien vers un autre dossier. Portcraft ne le suit pas, et la copie serait incomplète. Mets le vrai dossier à sa place, puis réessaie."),
	CRASHED("The server stopped by itself. The console shows why.", "Le serveur s'est arrêté tout seul. La console montre pourquoi."),
	NOT_AVAILABLE("This doesn't exist for your version of Minecraft yet.", "Cela n'existe pas encore pour ta version de Minecraft."),
	VIA_FABRIC_PLUS("You have the ViaFabricPlus mod: with ViaFabric too, the game wouldn't start anymore. Remove ViaFabricPlus first.",
			"Tu as le mod ViaFabricPlus : avec ViaFabric en plus, le jeu ne démarrerait plus. Retire d'abord ViaFabricPlus."),
	MODS_HALF_DONE("An earlier mod change was cut short. Finish it first, from the Portcraft menu.",
			"Un changement de mods a été coupé. Termine-le d'abord, depuis le menu de Portcraft."),
	MODS_CLASH("With these mods, the game wouldn't start anymore. Nothing has changed.", "Avec ces mods, le jeu ne démarrerait plus. Rien n'a changé."),
	NETWORK("The site didn't answer. Check your Internet connection, then try again.",
			"Le site n'a pas répondu. Vérifie ta connexion à Internet, puis réessaie."),
	INSTALL_FAILED("The server couldn't be installed. Try again, or choose another kind of server.",
			"L'installation du serveur a échoué. Réessaie, ou choisis un autre type de serveur."),
	CHECKSUM_MISMATCH("The downloaded file isn't the expected one, so it was deleted. Try again.",
			"Le fichier téléchargé n'est pas celui attendu, il a donc été supprimé. Réessaie."),
	DISK_FULL("There isn't enough disk space.", "Il n'y a pas assez de place sur le disque."),
	FILES("A file couldn't be read or written. If the server is running, stop it first.",
			"Un fichier n'a pas pu être lu ou écrit. Si le serveur tourne, arrête-le d'abord."),
	CANCELLED("Cancelled.", "Annulé.");

	private final String english;
	private final String french;

	ServerText(String english, String french) {
		this.english = english;
		this.french = french;
	}

	MutableComponent get(Object... values) {
		return Text.pick(english, french, values);
	}

	static ServerText of(ServerException.Reason reason) {
		return switch (reason) {
			case NOT_A_SERVER -> NOT_A_SERVER;
			case OTHER_JAR -> OTHER_JAR;
			case PROXY -> PROXY;
			case INSTALLER -> INSTALLER;
			case SEVERAL_SERVERS -> SEVERAL_SERVERS;
			case EULA -> EULA;
			case PORT_IN_USE -> PORT_IN_USE;
			case MEMORY -> MEMORY;
			case JAVA_TOO_OLD -> JAVA_TOO_OLD;
			case WORLD_IN_USE -> WORLD_IN_USE;
			case WORLD_TOO_NEW -> WORLD_TOO_NEW;
			case GAME_TOO_OLD -> GAME_TOO_OLD;
			case WORLD_LINKED -> WORLD_LINKED;
			case CRASHED -> CRASHED;
			case NOT_AVAILABLE -> NOT_AVAILABLE;
			case VIA_FABRIC_PLUS -> VIA_FABRIC_PLUS;
			case MODS_CLASH -> MODS_CLASH;
			case MODS_HALF_DONE -> MODS_HALF_DONE;
			case NETWORK -> NETWORK;
			case INSTALL_FAILED -> INSTALL_FAILED;
			case CHECKSUM_MISMATCH -> CHECKSUM_MISMATCH;
			case DISK_FULL -> DISK_FULL;
			case FILES -> FILES;
			case CANCELLED -> CANCELLED;
		};
	}

	static MutableComponent of(Progress progress) {
		MutableComponent text = (switch (progress.step()) {
			case LOOKING -> WORKING_LOOKING;
			case DOWNLOADING -> WORKING_DOWNLOADING;
			case INSTALLING -> WORKING_INSTALLING;
			case COPYING -> WORKING_COPYING;
		}).get(Text.safe(progress.detail()));
		int percent = progress.percent();
		return percent < 0 ? text : text.append(Text.french() ? " : " + percent + " %" : ": " + percent + "%");
	}

	/** L'état d'un serveur, avec sa couleur. */
	static MutableComponent of(Phase phase) {
		return switch (phase) {
			case STARTING -> STATE_STARTING.get().withStyle(ChatFormatting.YELLOW);
			case READY -> STATE_READY.get().withStyle(ChatFormatting.GREEN);
			case STOPPING -> STATE_STOPPING.get().withStyle(ChatFormatting.YELLOW);
			case STOPPED -> STATE_STOPPED.get().withStyle(ChatFormatting.GRAY);
			case FAILED -> STATE_FAILED.get().withStyle(ChatFormatting.RED);
		};
	}

	static MutableComponent of(Advice advice, ServerKind kind) {
		return switch (advice) {
			case FINE -> MEMORY_FINE.get().withStyle(ChatFormatting.GREEN);
			case LOW -> MEMORY_LOW.get(size(Memory.comfortable(kind))).withStyle(ChatFormatting.YELLOW);
			case TIGHT -> MEMORY_TIGHT.get().withStyle(ChatFormatting.YELLOW);
			case TOO_MUCH -> MEMORY_TOO_MUCH.get().withStyle(ChatFormatting.RED);
		};
	}

	/** « Paper 1.21.1 », ou « Paper » si la version n'est pas encore connue. */
	static String describe(SavedServer server) {
		String brand = Text.safe(server.brand());
		return server.gameVersion() == null ? brand : brand + " " + Text.safe(server.gameVersion());
	}

	/** Une taille de mémoire : « 2 Go », « 1,5 Go ». */
	static String size(int megabytes) {
		String number = String.format(Text.french() ? Locale.FRENCH : Locale.ENGLISH, "%.1f", megabytes / 1024.0);
		if (number.endsWith("0")) number = number.substring(0, number.length() - 2);
		return number + (Text.french() ? " Go" : " GB");
	}
}
