package portcraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.MutableComponent;
import portcraft.server.Property;
import portcraft.server.Property.Category;
import portcraft.server.Property.Words;

/** Les textes des réglages d'un serveur ; ceux de chaque réglage sont dans son catalogue. Voir {@link Text}. */
enum PropertyText {
	TITLE("Settings of {0}", "Réglages de {0}"),
	USEFUL("Most useful", "Les plus utiles"),
	EVERYTHING("See all", "Tout voir"),
	GENERAL("General", "Général"),
	PLAYERS("Players", "Joueurs"),
	WORLD("World", "Monde"),
	RULES("Difficulty and rules", "Difficulté et règles"),
	PERFORMANCE("Performance", "Performances"),
	NETWORK("Network", "Réseau"),
	SECURITY("Security", "Sécurité"),
	RESOURCE_PACK("Resource pack", "Pack de ressources"),
	REMOTE("Remote control", "Contrôle à distance"),
	OTHER("Others", "Autres"),
	TO_CHECK("Worth checking: {0}", "À vérifier : {0}"),

	SEARCH_HINT("Look for a setting", "Chercher un réglage"),
	SEARCH("Search", "Chercher"),
	SEARCH_RESULT("Search: {0}", "Recherche : {0}"),
	NOTHING_FOUND("No setting matches.", "Aucun réglage ne correspond."),
	OPEN_FILE("Open the file", "Ouvrir le fichier"),
	OPEN_FILE_HELP("Opens server.properties in a text editor. What you save there shows up here.",
			"Ouvre server.properties dans un éditeur de texte. Ce que tu y enregistres apparaît ici."),
	NO_FILE("This file doesn't exist yet. Change a setting, or start the server once.",
			"Ce fichier n'existe pas encore. Change un réglage, ou démarre une fois le serveur."),
	NOT_READ("The file server.properties can't be read. Open it to check it.",
			"Le fichier server.properties ne peut pas être lu. Ouvre-le pour le vérifier."),
	NOT_SAVED("The change wasn't saved: another program may be using the file. Try again.",
			"Le changement n'est pas enregistré : un autre programme se sert peut-être du fichier. Réessaie."),

	RUNNING("The server is running: a change counts from its next start.", "Le serveur tourne : un changement compte à son prochain démarrage."),
	APPLY("Apply now", "Appliquer maintenant"),
	APPLY_OFFER("The server can take this change right away.", "Le serveur peut prendre ce changement tout de suite."),
	APPLY_WAIT("Wait until the server has finished starting or stopping.", "Attends que le serveur ait fini de démarrer ou de s'arrêter."),
	APPLIED("The change was sent to the server.", "Le changement est envoyé au serveur."),

	EMPTY("empty", "vide"),
	NONE("chosen by the server", "au choix du serveur"),
	RANGE("from {0} to {1}", "de {0} à {1}"),
	AT_LEAST("{0} or more", "{0} ou plus"),
	RESET("Put back the original value: {0}", "Remettre d'origine : {0}"),
	RESET_SAFE("Put back the value that suits Portcraft: {0}", "Remettre la valeur qui convient à Portcraft : {0}"),
	RESET_REMOVE("Remove it: the server will choose its own value.", "Le retirer : le serveur choisira lui-même une valeur."),
	RESET_FIRST("Put back the value it had when you opened this screen: {0}", "Remettre la valeur qu'il avait à l'ouverture de cet écran : {0}"),
	ALREADY("It is already at this value: {0}", "Il est déjà à cette valeur : {0}"),
	CREATION("Only used when the world is created.", "Ne sert qu'à la création du monde."),
	CREATED("Only used when the world is created, and yours already exists. For a new world, change \"World folder\".",
			"Ne sert qu'à la création du monde, et le tien existe déjà. Pour un monde neuf, change « Dossier du monde »."),
	UNUSED("This version of Minecraft doesn't use it.", "Cette version de Minecraft ne s'en sert pas."),
	REFUSED("The server will refuse this value and use another one.", "Le serveur refusera cette valeur et en prendra une autre."),
	ENTER("The Enter key saves the number. So does leaving this screen.", "La touche Entrée enregistre le nombre. Quitter cet écran aussi."),

	ASK_ON("Turn on \"{0}\"?", "Activer « {0} » ?"),
	ASK_OFF("Turn off \"{0}\"?", "Désactiver « {0} » ?"),
	ON_ANYWAY("Turn on anyway", "Activer quand même"),
	OFF_ANYWAY("Turn off anyway", "Désactiver quand même"),

	SAVE("Save", "Enregistrer"),
	NEW_SECRET("New value", "Nouvelle valeur"),
	SECRET_HIDDEN("The current value stays hidden.", "La valeur actuelle reste cachée."),
	ORIGINAL("Original value: {0}", "Valeur d'origine : {0}"),
	WRONG_NUMBER("{0}: type a whole number, {1}.", "{0} : écris un nombre entier, {1}."),
	WRONG_LINK("Type a full link, which starts with https://", "Écris un lien complet, qui commence par https://"),
	WRONG_ADDRESS("Type an address like 127.0.0.1, without a port.", "Écris une adresse comme 127.0.0.1, sans numéro de port."),
	WRONG_FOLDER("This can't be the name of a folder. Avoid \\ / : * ? \" < > | and a dot at the end.",
			"Un dossier ne peut pas s'appeler ainsi. Évite \\ / : * ? \" < > | et un point à la fin."),
	WRONG_SHA1("The fingerprint has exactly 40 characters: digits, and letters from a to f.",
			"L'empreinte a exactement 40 caractères : des chiffres, et des lettres de a à f."),
	WRONG_UUID("An identifier looks like 123e4567-e89b-12d3-a456-426614174000.", "Un identifiant ressemble à 123e4567-e89b-12d3-a456-426614174000."),
	WRONG_JSON("This JSON is badly written. Check the braces, the quotes and the commas.",
			"Ce JSON est mal écrit. Vérifie les accolades, les guillemets et les virgules."),
	WRONG_KEY("The key has exactly 40 characters: letters without accents, and digits.",
			"La clé a exactement 40 caractères : des lettres sans accent, et des chiffres."),

	RULE("Game rule...", "Règle du jeu..."),
	RULE_HELP("Since Minecraft 1.21.9, this is no longer in server.properties: it is a game rule, kept in the world.",
			"Depuis Minecraft 1.21.9, ce n'est plus dans server.properties : c'est une règle du jeu, gardée dans le monde."),
	RULE_COMMAND("In the game, an operator (a server admin) can type this command, with true for yes or false for no:",
			"En jeu, un opérateur (un admin du serveur) peut taper cette commande, avec true pour oui ou false pour non :"),
	RULE_NOW("Right now: {0}", "En ce moment : {0}"),
	RULE_STOPPED("Start the server to change it from here.", "Démarre le serveur pour la changer d'ici."),
	TURN_ON("Turn on", "Activer"),
	TURN_OFF("Turn off", "Désactiver");

	private static final String MASK = "********";

	private final String english;
	private final String french;

	PropertyText(String english, String french) {
		this.english = english;
		this.french = french;
	}

	MutableComponent get(Object... values) {
		return Text.pick(english, french, values);
	}

	static MutableComponent pick(Words words) {
		return Text.pick(words.english(), words.french());
	}

	static PropertyText of(Category category) {
		return switch (category) {
			case GENERAL -> GENERAL;
			case PLAYERS -> PLAYERS;
			case WORLD -> WORLD;
			case RULES -> RULES;
			case PERFORMANCE -> PERFORMANCE;
			case NETWORK -> NETWORK;
			case SECURITY -> SECURITY;
			case RESOURCE_PACK -> RESOURCE_PACK;
			case REMOTE -> REMOTE;
			case OTHER -> OTHER;
		};
	}

	/** Une valeur telle qu'on la montre : jamais un mot de passe, et en rouge si le serveur la refusera. */
	static MutableComponent valueOf(Property property, String value) {
		if (value == null) return NONE.get().withStyle(ChatFormatting.GRAY);
		if (value.isEmpty() && property.accepts(value)) return EMPTY.get().withStyle(ChatFormatting.GRAY);
		if (property.traits().secret()) return Text.literal(MASK);
		Words name = property.nameOf(value);
		if (name != null) return pick(name);
		if (!property.accepts(value)) return Text.literal(clean(value)).withStyle(ChatFormatting.RED);
		if (property.type() != Property.Type.YES_NO) return Text.literal(clean(property.toTyped(value)));
		boolean yes = property.plain(value).equals("true");
		return (yes ? Text.YES : Text.NO).get().withStyle(yes ? ChatFormatting.WHITE : ChatFormatting.GRAY);
	}

	private static String clean(String text) {
		return text.replaceAll("[\\p{C}§]", "");
	}

	static MutableComponent rangeOf(Property property) {
		return property.max() >= Integer.MAX_VALUE ? AT_LEAST.get(property.min()) : RANGE.get(property.min(), property.max());
	}

	/** Ce qu'il faut corriger dans une valeur refusée. */
	static MutableComponent wrong(Property property) {
		if (property.type() == Property.Type.NUMBER) return WRONG_NUMBER.get(pick(property.label()).getString(), rangeOf(property).getString());
		return (switch (property.traits().format()) {
			case LINK -> WRONG_LINK;
			case ADDRESS -> WRONG_ADDRESS;
			case FOLDER -> WRONG_FOLDER;
			case SHA1 -> WRONG_SHA1;
			case UUID -> WRONG_UUID;
			case KEY -> WRONG_KEY;
			// Les autres textes acceptent tout ce qui se tape.
			case ANY, MOTD, MESSAGE, JSON -> WRONG_JSON;
		}).get();
	}
}
