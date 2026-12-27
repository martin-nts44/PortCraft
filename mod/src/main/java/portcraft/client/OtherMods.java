package portcraft.client;

import java.lang.reflect.Method;
import java.net.URI;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

/** Ce que Portcraft doit savoir des autres mods. Leurs réglages ne changent que le temps d'une partie, et jamais dans leurs fichiers. */
public final class OtherMods {
	/** Ami, dans le monde d'un hôte. */
	private static boolean inTunnel;
	private static volatile boolean inPortcraftGame;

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
		try {
			Object setting = Class.forName("com.seibel.distanthorizons.core.config.Config$Server").getField("enableAdaptiveTransferSpeed").get(null);
			for (Method method : setting.getClass().getMethods()) {
				if (method.getName().equals("setApiValue") && method.getParameterCount() == 2) {
					// null rend la main au réglage du joueur.
					method.invoke(setting, adapt ? Boolean.TRUE : null, "Portcraft");
					Sharing.LOGGER.info("Distant Horizons : débit {}", adapt ? "adapté à la liaison" : "rendu à son réglage");
					return;
				}
			}
			Sharing.LOGGER.info("Distant Horizons : réglage du débit introuvable");
		} catch (ClassNotFoundException absent) {
			// Pas installé.
		} catch (ReflectiveOperationException | LinkageError e) {
			Sharing.LOGGER.info("Distant Horizons : réglage du débit introuvable ({})", e.toString());
		}
	}
}
