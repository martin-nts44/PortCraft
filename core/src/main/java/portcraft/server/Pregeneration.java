package portcraft.server;

import java.nio.file.Path;
import java.util.List;

/**
 * Prépare d'avance une carte, avec Distant Horizons ou Chunky. Les deux ensemble se gênent : Distant Horizons arrête son travail pendant que
 * Chunky tourne, et ses paysages lointains gardent des trous. Quand il est là, c'est donc lui qui sert.
 * Ici, ce qui vaut partout, et les commandes de la console d'un serveur. Dans un monde solo, le mod parle directement aux deux autres.
 */
public final class Pregeneration {
	public enum Tool {
		DISTANT_HORIZONS("Distant Horizons"), CHUNKY("Chunky");

		private final String title;

		Tool(String title) {
			this.title = title;
		}

		public String title() {
			return title;
		}
	}

	/** Autour du centre, en chunks. Distant Horizons refuse moins de 32. */
	public static final List<Integer> RADII = List.of(32, 64, 128, 256);
	private static final int CHUNK = 16;
	/** Par chunk, paysages lointains compris. Mesuré à 15 Ko sans autre mod, arrondi vers le haut : ceux qui ajoutent du terrain en prennent plus. */
	private static final int CHUNK_BYTES = 25 * 1024;

	private Pregeneration() {
	}

	/** Ce qui peut préparer la carte de ce serveur, ou {@code null}. Lit des fichiers : hors du fil du jeu. */
	public static Tool tool(SavedServer server) {
		// Le plugin de Distant Horizons n'a pas cette commande : seul le mod compte.
		if (Addition.DISTANT_HORIZONS.hasMod(server)) return Tool.DISTANT_HORIZONS;
		try {
			if (server.kind().mods()) {
				for (Path file : JarInfo.jars(server.mods(), false)) if (JarInfo.mod(file).names().contains("chunky")) return Tool.CHUNKY;
			}
			if (server.kind().plugins()) {
				for (Path file : JarInfo.jars(server.plugins(), false)) if (JarInfo.plugin(file).names().contains("chunky")) return Tool.CHUNKY;
			}
		} catch (ServerException e) {
			// Le démarrage du serveur dira mieux ce qui ne va pas.
		}
		return null;
	}

	/** Le côté du carré préparé, en blocs. */
	public static int side(int radius) {
		return 2 * radius * CHUNK;
	}

	public static int chunks(int radius) {
		return 4 * radius * radius;
	}

	/** La place que prendra la carte sur le disque, à peu près. */
	public static long bytes(int radius) {
		return (long) chunks(radius) * CHUNK_BYTES;
	}

	/** La taille proposée après celle-ci. */
	public static int next(int radius) {
		return RADII.get((RADII.indexOf(radius) + 1) % RADII.size());
	}

	/**
	 * Les commandes qui lancent la préparation d'un serveur, autour du centre de son monde.
	 *
	 * @param processors ceux de ce PC, que le serveur partage avec le jeu
	 */
	public static List<String> start(Tool tool, int radius, Effort effort, int processors) {
		if (!RADII.contains(radius)) throw new IllegalArgumentException("rayon refusé");
		if (tool == Tool.CHUNKY) {
			return List.of(
					"chunky shape square",
					"chunky center 0 0",
					"chunky radius " + radius * CHUNK,
					// Depuis Chunky 1.5. Avant, la commande n'existe pas : il va alors à son propre rythme.
					"chunky limit " + effort.perSecond(),
					"chunky start");
		}
		return List.of(
				// D'origine, le mod en prend assez pour ralentir le jeu qui tourne à côté.
				"dh config threading.numberOfThreads " + effort.threads(processors),
				"dh config threading.threadRunTimeRatio " + effort.busy(),
				// Le seul réglage qui enregistre les chunks dans le monde, structures comprises. Les autres ne gardent qu'une image de loin.
				"dh config generation.chunkMode INTERNAL_SERVER",
				// Sinon le serveur fabriquerait sans fin de nouveaux chunks autour de chaque joueur.
				"dh config generation.bounds.centerChunk.x 0",
				"dh config generation.bounds.centerChunk.z 0",
				"dh config generation.bounds.radiusInChunks " + radius,
				"dh pregen start minecraft:overworld 0 0 " + radius);
	}

	/** Sans effet si rien n'est en cours : à envoyer aussi avant {@link #start}, qui refuserait une seconde préparation. */
	public static List<String> stop(Tool tool) {
		return tool == Tool.CHUNKY ? List.of("chunky cancel", "chunky confirm") : List.of("dh pregen stop");
	}
}
