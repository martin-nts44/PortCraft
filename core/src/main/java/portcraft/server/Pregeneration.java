package portcraft.server;

import java.util.List;

/**
 * Prépare d'avance la carte d'un serveur à mods avec Distant Horizons, par sa console. Chunky ferait la même chose, mais les deux se gênent :
 * Distant Horizons arrête son travail pendant que Chunky tourne, et ses paysages lointains gardent des trous.
 * Dans un monde solo, cette commande n'existe pas : le mod y dessine de lui-même autour des joueurs.
 */
public final class Pregeneration {
	/** Autour du centre du monde, en chunks. La commande refuse moins de 32. */
	public static final List<Integer> RADII = List.of(32, 64, 128);
	private static final int CHUNK = 16;

	private Pregeneration() {
	}

	/** Lit des fichiers : hors du fil du jeu. */
	public static boolean available(SavedServer server) {
		return Addition.DISTANT_HORIZONS.hasMod(server);
	}

	/** Le côté du carré préparé, en blocs. */
	public static int side(int radius) {
		return 2 * radius * CHUNK;
	}

	/**
	 * Les commandes qui lancent la préparation.
	 *
	 * @param processors ceux de ce PC, que le serveur partage avec le jeu
	 */
	public static List<String> start(int radius, int processors) {
		if (!RADII.contains(radius)) throw new IllegalArgumentException("rayon refusé");
		return List.of(
				// D'origine, le mod en prend assez pour ralentir le jeu qui tourne à côté.
				"dh config threading.numberOfThreads " + Math.max(1, processors / 4),
				// Le seul réglage qui enregistre les chunks dans le monde, structures comprises. Les autres ne gardent qu'une image de loin.
				"dh config generation.chunkMode INTERNAL_SERVER",
				// Sinon le serveur fabriquerait sans fin de nouveaux chunks autour de chaque joueur.
				"dh config generation.bounds.centerChunk.x 0",
				"dh config generation.bounds.centerChunk.z 0",
				"dh config generation.bounds.radiusInChunks " + radius,
				"dh pregen start minecraft:overworld 0 0 " + radius);
	}

	public static String stop() {
		return "dh pregen stop";
	}
}
