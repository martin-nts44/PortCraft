package portcraft.client;

import net.minecraft.client.gui.Font;

/** Le ping en chiffres dans la liste des joueurs (touche Tab), à la place des barres du jeu. */
public final class PingLabel {
	private static final int MOST = 9999;
	private static final int MARGIN = 3;

	private PingLabel() {
	}

	/** Le jeu envoie un nombre négatif quand il ne connaît pas le ping. */
	public static String text(int latency) {
		return latency < 0 ? "?" : Math.min(latency, MOST) + " ms";
	}

	/** Une couleur par barre du jeu, avec les mêmes limites. */
	public static int color(int latency) {
		if (latency < 0) return 0xFFAAAAAA;
		if (latency < 150) return 0xFF55FF55;
		if (latency < 300) return 0xFFFFFF55;
		if (latency < 600) return 0xFFFFAA00;
		return 0xFFFF5555;
	}

	/** Largeur à garder à droite du pseudo, au moins celle que le jeu gardait pour les barres. */
	public static int room(int kept, Font font) {
		return Math.max(kept, font.width(text(MOST)) + MARGIN);
	}
}
