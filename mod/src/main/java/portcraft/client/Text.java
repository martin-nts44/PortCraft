package portcraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.core.PortcraftException;
import portcraft.roles.Mode;
import portcraft.roles.Permission;
import portcraft.roles.Role;

/** Les textes du mod. Ils sont ici, et non dans des fichiers de langue, pour ne pas imposer Fabric API aux joueurs. */
enum Text {
	INVITE_FRIENDS("Invite friends", "Inviter des amis"),
	WORLD_OPEN_BUTTON("Friends: world open", "Amis : monde ouvert"),
	JOIN_FRIEND("Join a friend", "Rejoindre un ami"),
	BACK("Back", "Retour"),
	CANCEL("Cancel", "Annuler"),
	TRY_AGAIN("Try again", "Réessayer"),
	DONE("Done", "Terminé"),
	YES("Yes", "Oui"),
	NO("No", "Non"),

	PORTCRAFT("Portcraft", "Portcraft"),
	PORTCRAFT_HELP("Portcraft: join a friend or open your world to friends", "Portcraft : rejoindre un ami ou ouvrir ton monde à tes amis"),
	OR_HOST("Or open one of your worlds to your friends:", "Ou ouvre un de tes mondes à tes amis :"),
	HOST_WORLD("Host a world", "Héberger un monde"),
	HOST_INTRO("Choose a world or create one. It opens to your friends as soon as it has loaded.",
			"Choisis un monde ou crées-en un. Il s'ouvre à tes amis dès qu'il est chargé."),
	HOST_HINT("Portcraft: the world you play will open to your friends", "Portcraft : le monde choisi s'ouvrira à tes amis"),
	CHOOSE_WORLD("Choose a world", "Choisir un monde"),
	ASK_FIRST("Ask before letting in: {0}", "Demander avant l'entrée : {0}"),
	ASK_FIRST_HELP("Yes: you accept each new friend, so a leaked code isn't enough to get in. No: anyone with the code gets in.",
			"Oui : tu acceptes chaque nouvel ami, un code qui a fuité ne suffit donc pas. Non : toute personne qui a le code entre."),
	NEWCOMERS("Role for newcomers: {0}", "Rôle des nouveaux : {0}"),
	NEWCOMERS_TITLE("Role for newcomers", "Rôle des nouveaux"),
	NEWCOMERS_HELP("What someone can do the first time they come. You can change it later for each player.",
			"Ce que peut faire quelqu'un qui vient pour la première fois. Tu peux ensuite le changer pour chaque joueur."),

	UPDATES("Automatic updates: {0}", "Mises à jour automatiques : {0}"),
	UPDATES_HELP("Yes: when a new Portcraft is out, it is downloaded from GitHub and installed when you quit the game. No: you update it yourself.",
			"Oui : quand un nouveau Portcraft sort, il est téléchargé depuis GitHub et s'installe quand tu quittes le jeu. Non : tu le mets à jour toi-même."),
	UPDATE_READY("{0} will install when you quit", "La {0} s'installera en quittant"),
	UPDATE_DONE("Updated to {0}", "Mis à jour : version {0}"),

	PLAYERS_AND_ROLES("Players and roles", "Joueurs et rôles"),
	PLAYERS_WAITING("Players and roles ({0} waiting)", "Joueurs et rôles ({0} en attente)"),
	NO_PLAYER("No friend has come to this world yet.", "Aucun ami n'est encore venu dans ce monde."),
	WANTS_IN("{0} wants to join", "{0} veut entrer"),
	MANY_WANT_IN("{0} friends want to join", "{0} amis veulent entrer"),
	ACCEPT("Accept", "Accepter"),
	REFUSE("Refuse", "Refuser"),
	KICK("Kick", "Expulser"),
	BAN("Ban", "Bannir"),
	UNBAN("Unban", "Débannir"),
	FORGET("Forget", "Oublier"),
	BANNED_PLAYER("{0} (banned)", "{0} (banni)"),
	ROLE_OF("Role of {0}", "Rôle de {0}"),
	CURRENT("{0} (current)", "{0} (actuel)"),

	ROLES("Roles and permissions", "Rôles et permissions"),
	ROLE_TITLE("Role", "Rôle"),
	NEW_ROLE("New role", "Nouveau rôle"),
	NEW_ROLE_NAME("My role", "Mon rôle"),
	ROLE_NAME("Role name", "Nom du rôle"),
	DELETE_ROLE("Delete this role", "Supprimer ce rôle"),
	BUILT_IN("This built-in role can't be changed. Create a new role to choose everything yourself.",
			"Ce rôle intégré ne se modifie pas. Crée un nouveau rôle pour tout choisir toi-même."),
	ROLE_VISITOR("Visitor", "Visiteur"),
	ROLE_PLAYER("Player", "Joueur"),
	ROLE_ADMIN("Admin", "Admin"),

	GAME_MODE("Game mode: {0}", "Mode de jeu : {0}"),
	GAME_MODE_HELP("The world's mode is the one in \"World settings\".", "Le mode du monde est celui des « Réglages du monde »."),
	MODE_WORLD("the world's", "celui du monde"),
	MODE_SURVIVAL("survival", "survie"),
	MODE_CREATIVE("creative", "créatif"),
	MODE_ADVENTURE("adventure", "aventure"),
	MODE_SPECTATOR("spectator", "spectateur"),
	CAN_BUILD("Build and break: {0}", "Construire et casser : {0}"),
	CAN_BUILD_HELP("Place and break blocks.", "Poser et casser des blocs."),
	CAN_CONTAINERS("Open chests: {0}", "Ouvrir les coffres : {0}"),
	CAN_CONTAINERS_HELP("Open chests, barrels, furnaces and everything that holds items.",
			"Ouvrir les coffres, tonneaux, fours et tout ce qui contient des objets."),
	CAN_USE("Doors and buttons: {0}", "Portes et boutons : {0}"),
	CAN_USE_HELP("Use doors, buttons, levers, and interact with villagers and animals.",
			"Utiliser les portes, boutons et leviers, et interagir avec les villageois et les animaux."),
	CAN_HIT_PLAYERS("Hit players: {0}", "Frapper les joueurs : {0}"),
	CAN_HIT_PLAYERS_HELP("Hurt other players.", "Blesser les autres joueurs."),
	CAN_HIT_MOBS("Hit creatures: {0}", "Frapper les créatures : {0}"),
	CAN_HIT_MOBS_HELP("Hurt monsters, animals and villagers.", "Blesser les monstres, les animaux et les villageois."),
	CAN_COMMANDS("Commands: {0}", "Commandes : {0}"),
	CAN_COMMANDS_HELP("Use cheat commands, such as /gamemode or /give. Only for people you trust.",
			"Utiliser les commandes, comme /gamemode ou /give. Seulement pour des gens de confiance."),

	OPEN_WORLD("Open my world to friends", "Ouvrir mon monde aux amis"),
	COPY_LINK("Copy invite link", "Copier le lien"),
	COPY_CODE("Copy invite code", "Copier le code"),
	STOP_SHARING("Stop sharing", "Arrêter le partage"),

	INTRO_LOCAL("Your world stays on this PC. Friends join with a code, and nobody has to touch their router.",
			"Ton monde reste sur ce PC. Tes amis entrent avec un code, sans toucher à leur box."),
	INTRO_RELAY("Traffic goes through Cloudflare's free relay, encrypted, so friends never see your IP address.",
			"Le trafic passe, chiffré, par le relais gratuit de Cloudflare : tes amis ne voient jamais ton adresse IP."),
	INTRO_DOWNLOAD("The first time, the mod downloads Cloudflare's connection tool (up to 56 MB).",
			"La première fois, le mod télécharge l'outil de connexion de Cloudflare (56 Mo au plus)."),
	OFFLINE_ACCOUNT("Your game runs on an offline account, so it can't check your friends' accounts. Keep \"Ask before letting in\" on, or restart it with your Microsoft account.",
			"Ton jeu est lancé avec un compte hors ligne : il ne peut pas vérifier le compte de tes amis. Garde « Demander avant l'entrée », ou relance-le avec ton compte Microsoft."),
	INTRO_TRUST("Anyone with the code can join. Only send it to people you trust: they will see which mods they need to play with you.",
			"Toute personne qui a le code peut entrer. Ne l'envoie qu'à des gens de confiance : ils verront les mods qu'il leur faut pour jouer avec toi."),

	DOWNLOADING("Downloading the connection tool: {0}%", "Téléchargement de l'outil de connexion : {0} %"),
	STARTING("Connecting to the relay...", "Connexion au relais..."),
	CHECKING("Waiting for the relay to open the way: {0} s", "Attente de l'ouverture du relais : {0} s"),
	CHECKING_TIME("It's usually quick, but it can take two or three minutes.", "C'est en général rapide, mais ça peut prendre deux ou trois minutes."),
	KEEP_PLAYING("You can play in the meantime: a chat message will tell you when it's ready.",
			"Tu peux jouer en attendant : un message dans le chat te préviendra quand ce sera prêt."),

	READY("Your world is open", "Ton monde est ouvert"),
	LINK_COPIED("The invite link is copied. Paste it to your friends.", "Le lien d'invitation est copié. Colle-le à tes amis."),
	CODE_HIDDEN("It is never shown on screen, so you can stream safely.", "Il n'est jamais affiché : tu peux streamer sans risque."),
	NO_FRIEND_YET("No friend connected yet", "Aucun ami connecté pour l'instant"),
	ONE_FRIEND("1 friend connected", "1 ami connecté"),
	MANY_FRIENDS("{0} friends connected", "{0} amis connectés"),

	CHAT_READY("[Portcraft] Your world is open. Open the pause menu to copy the invite link.",
			"[Portcraft] Ton monde est ouvert. Ouvre le menu pause pour copier le lien d'invitation."),
	CHAT_FAILED("[Portcraft] Sharing has stopped: {0}", "[Portcraft] Le partage s'est arrêté : {0}"),

	CHAT_REQUEST("[Portcraft] {0} wants to join. Open the pause menu to answer.",
			"[Portcraft] {0} veut entrer. Ouvre le menu pause pour répondre."),

	PASTE_CODE("Paste the link or code your friend sent you.", "Colle le lien ou le code que ton ami t'a envoyé."),
	CODE_FOUND("An invite was found in your clipboard.", "Une invitation a été trouvée dans ton presse-papiers."),
	CODE_FIELD("Invite link or code", "Lien ou code d'invitation"),
	CODE_HINT("Link or code", "Lien ou code"),
	JOIN("Join", "Rejoindre"),
	JOINING("Looking for your friend's world...", "Recherche du monde de ton ami..."),
	WAITING_FOR_HOST("Your friend has to let you in. They have just been told that you're here.",
			"Ton ami doit accepter ton arrivée. Il vient d'être prévenu que tu es là."),
	OTHER_VERSION("Your friend plays Minecraft {0} and you play {1}. You both need the same version.",
			"Ton ami joue en Minecraft {0} et toi en {1}. Il faut la même version des deux côtés."),

	TRANSFER_REFUSED("This world tried to send you to another server. Portcraft refused, because that server would have seen your IP address.",
			"Ce monde a voulu t'envoyer vers un autre serveur. Portcraft a refusé, car ce serveur aurait vu ton adresse IP."),

	BAD_CODE("This link or code is incomplete. Copy it again in full.", "Ce lien ou ce code est incomplet. Recopie-le en entier."),
	INVITE_EXPIRED("This invite no longer works. Ask your friend for a new one: it changes every time the world is shared.",
			"Cette invitation ne marche plus. Demandes-en une nouvelle à ton ami : elle change à chaque partage."),
	REFUSED("Your friend didn't let you in.", "Ton ami a refusé ton entrée."),
	BANNED("You are banned from this world.", "Tu es banni de ce monde."),
	NO_ANSWER("Your friend didn't answer. Tell them you're coming, then try again.",
			"Ton ami n'a pas répondu. Préviens-le que tu arrives, puis réessaie."),
	OTHER_MOD_VERSION("Your friend has another version of Portcraft. You both need the same one.",
			"Ton ami a une autre version de Portcraft. Il faut la même des deux côtés."),
	NETWORK("The relay can't be reached. Check your Internet connection, then try again.",
			"Le relais est injoignable. Vérifie ta connexion à Internet, puis réessaie."),
	UNSUPPORTED_SYSTEM("Sharing a world doesn't work on this system. You can still join your friends.",
			"Partager un monde ne marche pas sur ce système. Tu peux quand même rejoindre tes amis."),
	DOWNLOAD_FAILED("The connection tool couldn't be downloaded. Check your Internet connection, then try again.",
			"L'outil de connexion n'a pas pu être téléchargé. Vérifie ta connexion à Internet, puis réessaie."),
	CHECKSUM_MISMATCH("The downloaded tool isn't the expected file, so it was deleted. Try again.",
			"L'outil téléchargé n'est pas le fichier attendu, il a donc été supprimé. Réessaie."),
	TUNNEL_FAILED("The relay didn't answer. Wait a minute, then try again.",
			"Le relais n'a pas répondu. Attends une minute, puis réessaie."),
	TUNNEL_BUSY("Cloudflare is limiting your connection: too many shares in a row. Wait at least 30 minutes; trying again sooner can make it longer.",
			"Cloudflare limite ta connexion : trop de partages d'affilée. Attends au moins 30 minutes ; réessayer plus tôt peut allonger l'attente."),
	TUNNEL_LOST("The connection to the relay was lost. Share again to get a new invite.",
			"La connexion au relais est perdue. Relance le partage pour avoir une nouvelle invitation."),
	UNKNOWN_PROBLEM("Something went wrong. Try again in a moment.", "Quelque chose s'est mal passé. Réessaie dans un instant."),
	WORLD_CLOSED("Another mod closed this world to other players. Share it again to get a new invite.",
			"Un autre mod a refermé ce monde aux autres joueurs. Relance le partage pour avoir une nouvelle invitation."),
	WORLD_NOT_OPENED("Minecraft couldn't open this world to other players.",
			"Minecraft n'a pas pu ouvrir ce monde à d'autres joueurs."),

	OPEN_SERVER("Open my server to friends", "Ouvrir mon serveur aux amis"),
	SERVER_READY("Your server is open", "Ton serveur est ouvert"),
	SERVER_OPEN_BUTTON("Friends: server open", "Amis : serveur ouvert"),
	KEEP_PLAYING_SERVER("You can play in the meantime: you'll be told when it's ready.",
			"Tu peux jouer en attendant : tu seras prévenu quand ce sera prêt."),
	CHAT_SERVER_READY("[Portcraft] Your server is open. Open the pause menu to copy the invite link.",
			"[Portcraft] Ton serveur est ouvert. Ouvre le menu pause pour copier le lien d'invitation."),
	SHARING_STOPPED("Sharing has stopped", "Le partage s'est arrêté"),
	PLAYERS("Players", "Joueurs"),
	PLAYERS_ONLY_WAITING("Players ({0} waiting)", "Joueurs ({0} en attente)"),
	NO_PLAYER_ON_SERVER("No friend has come to this server yet.", "Aucun ami n'est encore venu sur ce serveur."),
	SERVER_RIGHTS("What each player can do is set on the server, with LuckPerms or the /op command.",
			"Les droits de chacun se règlent sur le serveur, avec LuckPerms ou la commande /op."),
	SERVER_NOT_READY("Start your server first, then invite your friends.", "Démarre d'abord ton serveur, puis invite tes amis."),
	SERVER_OTHER_VERSION("Your server runs Minecraft {0} and you play {1}. The invite gives your friends your game's version, so both must be the same. You can still play on this server.",
			"Ton serveur est en Minecraft {0} et tu joues en {1}. L'invitation donne à tes amis la version de ton jeu : il faut donc la même des deux côtés. Tu peux quand même jouer sur ce serveur."),
	GAME_UNREACHABLE("Your server doesn't answer on this PC. In its settings, set \"server-ip\" to 127.0.0.1, restart it, then try again.",
			"Ton serveur ne répond pas sur ce PC. Dans ses réglages, mets « server-ip » à 127.0.0.1, redémarre-le, puis réessaie."),
	SERVER_OFFLINE("This server doesn't check accounts (online-mode=false). Portcraft checks the name of friends who use your invite. Anyone who gets in another way, such as your local network, can take any name, even yours.",
			"Ce serveur ne vérifie pas les comptes (online-mode=false). Portcraft contrôle le pseudo des amis qui passent par ton invitation. Quelqu'un qui entre autrement, par ton réseau local par exemple, peut prendre n'importe quel pseudo, même le tien."),
	SERVER_SHARED("Your server is already open to your friends. Only one can be shared at a time: stop sharing the server to open a world.",
			"Ton serveur est déjà ouvert à tes amis. Un seul partage est possible à la fois : arrête celui du serveur pour ouvrir un monde."),
	WORLD_SHARED("Your world is already open to your friends. Only one can be shared at a time: stop sharing the world to open your server.",
			"Ton monde est déjà ouvert à tes amis. Un seul partage est possible à la fois : arrête celui du monde pour ouvrir ton serveur."),
	NOT_COPIED("Copy the link, then send it to your friends.", "Copie le lien, puis envoie-le à tes amis."),
	CODE_COPIED("The invite code is copied. Paste it to your friends.", "Le code d'invitation est copié. Colle-le à tes amis."),
	TOO_SLOW("Your friend's game stopped waiting. Join again: they won't have to let you in a second time.",
			"Le jeu de ton ami n'attendait plus. Rejoins-le à nouveau : il n'aura pas à t'accepter une seconde fois.");

	private final String english;
	private final String french;

	Text(String english, String french) {
		this.english = english;
		this.french = french;
	}

	MutableComponent get(Object... values) {
		return pick(english, french, values);
	}

	/** Le texte dans la langue du jeu ; {@code {0}}, {@code {1}}... reçoivent les valeurs. */
	static MutableComponent pick(String english, String french, Object... values) {
		String text = french() ? french : english;
		for (int i = 0; i < values.length; i++) text = text.replace("{" + i + "}", String.valueOf(values[i]));
		return Component.literal(text);
	}

	static boolean french() {
		return Minecraft.getInstance().getLanguageManager().getSelected().startsWith("fr");
	}

	/** Un texte venu d'ailleurs, comme un pseudo : sans codes de couleur ni caractères invisibles, et de longueur bornée. */
	static String safe(String text) {
		String clean = text.replaceAll("[\\p{C}§]", "");
		return clean.length() > 24 ? clean.substring(0, 24) : clean;
	}

	static MutableComponent literal(String text) {
		return Component.literal(text);
	}

	static MutableComponent nameOf(Role role) {
		return switch (role.id()) {
			case "visitor" -> ROLE_VISITOR.get();
			case "player" -> ROLE_PLAYER.get();
			case "admin" -> ROLE_ADMIN.get();
			default -> literal(safe(role.name()));
		};
	}

	static MutableComponent nameOf(Mode mode) {
		return (switch (mode) {
			case WORLD -> MODE_WORLD;
			case SURVIVAL -> MODE_SURVIVAL;
			case CREATIVE -> MODE_CREATIVE;
			case ADVENTURE -> MODE_ADVENTURE;
			case SPECTATOR -> MODE_SPECTATOR;
		}).get();
	}

	/** Libellé d'une permission ; {@code {0}} reçoit oui ou non. */
	static Text nameOf(Permission permission) {
		return switch (permission) {
			case BUILD -> CAN_BUILD;
			case CONTAINERS -> CAN_CONTAINERS;
			case USE -> CAN_USE;
			case HIT_PLAYERS -> CAN_HIT_PLAYERS;
			case HIT_MOBS -> CAN_HIT_MOBS;
			case COMMANDS -> CAN_COMMANDS;
		};
	}

	static Text helpFor(Permission permission) {
		return switch (permission) {
			case BUILD -> CAN_BUILD_HELP;
			case CONTAINERS -> CAN_CONTAINERS_HELP;
			case USE -> CAN_USE_HELP;
			case HIT_PLAYERS -> CAN_HIT_PLAYERS_HELP;
			case HIT_MOBS -> CAN_HIT_MOBS_HELP;
			case COMMANDS -> CAN_COMMANDS_HELP;
		};
	}

	static Text of(PortcraftException.Reason reason) {
		return switch (reason) {
			case BAD_CODE -> BAD_CODE;
			case INVITE_EXPIRED -> INVITE_EXPIRED;
			case OTHER_MOD_VERSION -> OTHER_MOD_VERSION;
			case REFUSED -> REFUSED;
			case BANNED -> BANNED;
			case NO_ANSWER -> NO_ANSWER;
			case TOO_SLOW -> TOO_SLOW;
			case NETWORK -> NETWORK;
			case UNSUPPORTED_SYSTEM -> UNSUPPORTED_SYSTEM;
			case DOWNLOAD_FAILED -> DOWNLOAD_FAILED;
			case CHECKSUM_MISMATCH -> CHECKSUM_MISMATCH;
			case TUNNEL_FAILED -> TUNNEL_FAILED;
			case TUNNEL_BUSY -> TUNNEL_BUSY;
			case TUNNEL_LOST -> TUNNEL_LOST;
			case GAME_UNREACHABLE -> GAME_UNREACHABLE;
			default -> UNKNOWN_PROBLEM;
		};
	}
}
