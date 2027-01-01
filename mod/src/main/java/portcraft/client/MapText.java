package portcraft.client;

import net.minecraft.network.chat.MutableComponent;
import portcraft.server.Effort;

/** Les textes de la préparation de la carte, en solo comme sur un serveur. */
enum MapText {
	TITLE("Prepare the map", "Préparer la carte"),
	BUTTON_AT("Map: {0}%", "Carte : {0} %"),
	BUTTON_HELP("Creates the land ahead of time, so that exploring it doesn't slow the game down.",
			"Crée le terrain d'avance, pour que l'explorer ne ralentisse pas le jeu."),

	WHAT_HERE("{0} creates the land around you ahead of time and saves it: no more slowdowns when you explore it.",
			"{0} crée d'avance le terrain autour de toi et l'enregistre : l'explorer ne ralentit plus le jeu."),
	WHAT_NEW("{0} will create the land around your starting point ahead of time: no more slowdowns when you explore it.",
			"{0} créera d'avance le terrain autour de ton point de départ : l'explorer ne ralentira plus le jeu."),
	WHAT_SERVER("{0} creates the land around the center of the world ahead of time and saves it.",
			"{0} crée d'avance le terrain autour du centre du monde et l'enregistre."),
	ALREADY_SEEN("Where Distant Horizons has already drawn the far landscape, it creates nothing more.",
			"Là où Distant Horizons a déjà dessiné le paysage au loin, il ne crée rien de plus."),

	FOR_NEW("Prepare the map: {0}", "Préparer la carte : {0}"),
	SIZE("Size: {0} x {0} blocks", "Taille : {0} x {0} blocs"),
	SIZE_HELP("Takes about {0} on the disk. Beyond it, the land is created when you explore it, as usual.",
			"Prend environ {0} sur le disque. Au-delà, le terrain se crée quand on l'explore, comme d'habitude."),
	NO_ROOM("Not enough room on the disk: about {0} needed, {1} left.", "Pas assez de place sur le disque : il faut environ {0}, il reste {1}."),
	TOOL("With: {0}", "Avec : {0}"),
	TOOL_HELP("Both can do it. Distant Horizons also draws the far landscape, and the two get in each other's way if they work together.",
			"Les deux savent le faire. Distant Horizons dessine en plus le paysage au loin, et les deux se gênent s'ils travaillent ensemble."),

	EFFORT("Processor: {0}", "Processeur : {0}"),
	GENTLE("in the background", "en arrière-plan"),
	GENTLE_HELP("Slow, to keep playing without feeling it.", "Lent, pour continuer à jouer sans le sentir."),
	STEADY("medium", "moyen"),
	STEADY_HELP("Faster. The game may stutter a little.", "Plus rapide. Le jeu peut saccader un peu."),
	FULL("full speed", "à fond"),
	FULL_HELP("As fast as this PC can. Best done without playing.", "Aussi vite que ce PC le peut. À faire plutôt sans jouer."),
	FULL_NEW("At full speed, the game waits on a screen that shows how far it is. You can start playing whenever you want.",
			"À fond, le jeu attend sur un écran qui montre où ça en est. Tu peux commencer à jouer quand tu veux."),

	START("Start", "Commencer"),
	STOP("Stop", "Arrêter"),
	PLAY("Play meanwhile", "Jouer en attendant"),
	PLAY_HELP("Goes on in the background.", "Continue en arrière-plan."),
	GETTING_READY("Getting ready...", "Ça se prépare..."),
	PROGRESS("{0}% of {1} x {1} blocks", "{0} % de {1} x {1} blocs"),
	PACE("{0} chunks per second", "{0} chunks par seconde"),
	PACE_LEFT("{0} chunks per second, about {1} left", "{0} chunks par seconde, encore {1} environ"),
	PAUSED("The game is paused while this screen is open: nothing can happen to you.",
			"Le jeu est en pause tant que cet écran est ouvert : rien ne peut t'arriver."),

	DONE("The map is ready.", "La carte est prête."),
	STOPPED("Stopped. What is done is kept.", "Arrêtée. Ce qui est fait est gardé."),
	RESUMED("Still preparing the map", "La carte se prépare encore"),
	STARTED("Preparing the map", "La carte se prépare"),
	INTERRUPTED("{0} stopped before the end. What is done is kept.", "{0} s'est arrêté avant la fin. Ce qui est fait est gardé."),
	BUSY("Chunky is already at work in this world. Stop it with /chunky cancel, or let it finish.",
			"Chunky travaille déjà dans ce monde. Arrête-le avec /chunky cancel, ou laisse-le finir."),
	FAILED("{0} didn't start. Maybe this version of the mod isn't supported.", "{0} n'a pas démarré. Cette version du mod n'est peut-être pas prise en charge."),

	SERVER_WITHOUT("Add the Distant Horizons or Chunky mod to this server first.", "Ajoute d'abord le mod Distant Horizons ou Chunky à ce serveur."),
	SERVER_WITHOUT_PLUGIN("Add the Chunky plugin to this server first.", "Ajoute d'abord le plugin Chunky à ce serveur."),
	SERVER_STARTED("Preparing the map. The server's console shows how far it is.", "La carte se prépare. La console du serveur dit où ça en est."),
	SERVER_OLD_CHUNKY("Before its version 1.5, Chunky always goes at its own pace.", "Avant sa version 1.5, Chunky va toujours à son propre rythme.");

	private final String english;
	private final String french;

	MapText(String english, String french) {
		this.english = english;
		this.french = french;
	}

	MutableComponent get(Object... values) {
		return Text.pick(english, french, values);
	}

	static MapText of(Effort effort) {
		return switch (effort) {
			case GENTLE -> GENTLE;
			case STEADY -> STEADY;
			case FULL -> FULL;
		};
	}

	static MapText help(Effort effort) {
		return switch (effort) {
			case GENTLE -> GENTLE_HELP;
			case STEADY -> STEADY_HELP;
			case FULL -> FULL_HELP;
		};
	}

	/** « 40 s », « 12 min », « 1 h 20 ». */
	static String time(long seconds) {
		if (seconds < 60) return seconds + " s";
		long minutes = (seconds + 30) / 60;
		if (minutes < 60) return minutes + " min";
		return minutes / 60 + " h" + (minutes % 60 == 0 ? "" : String.format(" %02d", minutes % 60));
	}
}
