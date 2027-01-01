package portcraft.client;

import java.lang.reflect.Method;
import java.net.URI;
import java.util.Objects;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import portcraft.Platform;
import portcraft.server.Effort;
import portcraft.server.Throttle;

/** Ce que Portcraft doit savoir des autres mods. Leurs réglages ne changent que le temps d'une partie, et jamais dans leurs fichiers. */
public final class OtherMods {
	/** Ami, dans le monde d'un hôte. */
	private static boolean inTunnel;
	private static volatile boolean inPortcraftGame;

	/** Le débit d'origine des paysages de Distant Horizons vers chaque ami, en Ko/s. */
	private static final int LANDSCAPES = 500;
	private static final int LEAST = 20;
	/** En millisecondes : au-delà, les amis sentent le retard. */
	private static final long LATE = 100;
	private static int rate = LANDSCAPES;
	private static volatile boolean crowded;
	/** {@code null} tant qu'aucun ami n'est là. */
	private static Throttle throttle;

	private OtherMods() {
	}

	/** Appelé à chaque tick. */
	static void follow(Minecraft minecraft) {
		ServerData server = minecraft.getCurrentServer();
		boolean now = server != null && server == JoinScreen.joined();
		inPortcraftGame = now || Sharing.active();
		if (now == inTunnel) return;
		inTunnel = now;
		distantHorizons(now);
	}

	/** Vrai chez l'hôte comme chez l'ami, depuis n'importe quel fil. */
	public static boolean inPortcraftGame() {
		return inPortcraftGame;
	}

	/** Vrai si la liaison vers les amis a du retard. Depuis n'importe quel fil. */
	public static boolean crowded() {
		return crowded;
	}

	/**
	 * Hôte d'un monde solo, une fois par seconde. Distant Horizons envoie ses paysages à chaque ami sans compter les autres, et prend la moitié du
	 * processeur : il laisse maintenant passer le jeu, qui emprunte la même liaison, et ne prend que ce que ce PC peut lui donner.
	 *
	 * @param friends 0 rend la main aux réglages du joueur
	 * @param waiting voir {@link portcraft.core.HostSession#waitingMillis}
	 * @param tick ce que dure un tick du monde, en nanosecondes
	 */
	static void share(int friends, long waiting, long tick) {
		crowded = friends > 0 && waiting > LATE;
		if (friends == 0) throttle = null;
		else if (throttle == null) throttle = new Throttle(Effort.STEADY, Runtime.getRuntime().availableProcessors());
		if (!Platform.isModLoaded("distanthorizons")) return;
		rate = friends == 0 ? LANDSCAPES : crowded ? Math.max(LEAST, rate * 7 / 10) : Math.min(LANDSCAPES, rate + 25);
		try {
			atMost("Server", "playerBandwidthLimit", rate == LANDSCAPES ? null : rate);
			// Pendant qu'il prépare la carte, c'est le joueur qui a choisi la part du processeur.
			if (!MapWork.horizons()) {
				if (throttle != null) throttle.follow(Throttle.load(), tick, crowded);
				atMost("Common$MultiThreading", "numberOfThreads", throttle == null ? null : throttle.threads());
			}
		} catch (ReflectiveOperationException | LinkageError e) {
			Sharing.LOGGER.debug("Distant Horizons : réglages du partage introuvables", e);
		}
	}

	/** Plafonne un réglage de Distant Horizons. {@code null} le rend au joueur, comme un plafond au-dessus de ce qu'il a choisi. */
	private static void atMost(String group, String name, Integer most) throws ReflectiveOperationException {
		Object setting = setting(group, name);
		if (setting == null) return;
		Object chosen = setting.getClass().getMethod("getTrueValue").invoke(setting);
		// Pour le débit, 0 veut dire sans limite.
		Integer value = most != null && chosen instanceof Integer mine && mine > 0 && mine <= most ? null : most;
		if (!Objects.equals(setting.getClass().getMethod("getApiValue").invoke(setting), value)) horizons(group, name, value);
	}

	/** Vrai si cette image vient du site de Mojang, que le jeu interroge de toute façon pour l'apparence des joueurs. */
	public static boolean isMojangSkin(String url) {
		try {
			return "textures.minecraft.net".equalsIgnoreCase(URI.create(url).getHost());
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	/**
	 * L'hôte envoie ses paysages lointains à un débit fixe, sans regarder si la liaison suit : sur un tunnel lent, ils
	 * s'accumulent devant tout le reste et le jeu répond en retard. Distant Horizons sait s'adapter, mais pas d'origine.
	 */
	private static void distantHorizons(boolean adapt) {
		if (!Platform.isModLoaded("distanthorizons")) return;
		try {
			if (horizons("Server", "enableAdaptiveTransferSpeed", adapt ? Boolean.TRUE : null)) {
				Sharing.LOGGER.info("Distant Horizons : débit {}", adapt ? "adapté à la liaison" : "rendu à son réglage");
			} else {
				Sharing.LOGGER.info("Distant Horizons : réglage du débit introuvable");
			}
		} catch (ReflectiveOperationException | LinkageError e) {
			Sharing.LOGGER.info("Distant Horizons : réglage du débit introuvable ({})", e.toString());
		}
	}

	/**
	 * Change un réglage de Distant Horizons, sans toucher à son fichier : il reprend la valeur du joueur au prochain lancement du jeu.
	 *
	 * @param group là où il range ce réglage, comme « Common$WorldGenerator »
	 * @param value {@code null} rend la main au réglage du joueur
	 * @return faux si cette version du mod n'a pas ce réglage
	 */
	static boolean horizons(String group, String name, Object value) throws ReflectiveOperationException {
		Object setting = setting(group, name);
		if (setting == null) return false;
		for (Method method : setting.getClass().getMethods()) {
			if (!method.getName().equals("setApiValue")) continue;
			// Avant la version 3.3, il ne demandait pas qui change le réglage.
			if (method.getParameterCount() == 1) method.invoke(setting, value);
			else if (method.getParameterCount() == 2) method.invoke(setting, value, "Portcraft");
			else continue;
			return true;
		}
		return false;
	}

	private static Object setting(String group, String name) throws IllegalAccessException {
		try {
			return Class.forName("com.seibel.distanthorizons.core.config.Config$" + group).getField(name).get(null);
		} catch (ClassNotFoundException | NoSuchFieldException absent) {
			return null;
		}
	}

	/** Vrai si un mod installé contient cette classe. Ne la démarre pas. */
	static boolean exists(String name) {
		try {
			Class.forName(name, false, OtherMods.class.getClassLoader());
			return true;
		} catch (ClassNotFoundException | LinkageError absent) {
			return false;
		}
	}
}
