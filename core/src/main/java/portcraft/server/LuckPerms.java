package portcraft.server;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Le gestionnaire de droits LuckPerms, installé si le joueur coche la case. Il ne marche que sur un serveur, pas dans un monde solo ouvert. */
public final class LuckPerms {
	static final String PROJECT = "Vebnzrzj";

	private LuckPerms() {
	}

	/** Vrai si LuckPerms existe pour ce serveur. Ne demande rien au réseau. */
	public static boolean available(ServerKind kind, String brand, String gameVersion) {
		if (gameVersion == null || !Modrinth.VERSIONS.contains(gameVersion)) return false;
		if (kind.plugins()) return true;
		String loader = kind.mods() ? Modrinth.loader(brand) : null;
		// Aucun fichier pour les mods en 1.21.2 : l'auteur est passé directement à 1.21.3.
		return ("fabric".equals(loader) || "neoforge".equals(loader)) && !gameVersion.equals("1.21.2");
	}

	/** Regarde dans les fichiers, et non leur nom : hors du fil du jeu. Faux si le dossier ne se lit pas. */
	public static boolean installed(SavedServer server) {
		try {
			if (server.kind().plugins()) {
				for (Path file : JarInfo.jars(server.plugins(), false)) if (JarInfo.plugin(file).names().contains("luckperms")) return true;
			}
			if (server.kind().mods()) {
				for (Path file : JarInfo.jars(server.mods(), false)) if (JarInfo.mod(file).names().contains("luckperms")) return true;
			}
		} catch (ServerException e) {
			// L'installation dira mieux ce qui ne va pas.
		}
		return false;
	}

	/** Installe ou met à jour LuckPerms, avec Fabric API si elle manque sur un serveur Fabric. Bloquant : hors du fil du jeu. */
	public static Modrinth.Installed install(SavedServer server, Progress progress) throws ServerException {
		if (!available(server.kind(), server.brand(), server.gameVersion())) {
			throw new ServerException(ServerException.Reason.NOT_AVAILABLE, "LuckPerms : rien pour " + server.brand() + " " + server.gameVersion());
		}
		return Modrinth.install(PROJECT, server, progress);
	}

	/**
	 * Les commandes de console qui donnent tous les droits à l'hôte, à envoyer une fois le serveur prêt.
	 *
	 * @param player celui que verra le serveur : celui du compte s'il vérifie les comptes, sinon celui tiré du pseudo
	 * @throws IllegalArgumentException si ce n'est pas un pseudo de Minecraft : il finirait dans une commande
	 */
	public static List<String> makeOwner(UUID player, String name) {
		if (!name.matches("[A-Za-z0-9_]{1,16}")) throw new IllegalArgumentException("pseudo refusé");
		// LuckPerms ne connaît pas encore le pseudo d'un joueur jamais venu, d'où l'UUID. Hors de Bukkit, être opérateur ne lui suffit pas.
		return List.of("op " + name, "lp user " + player + " permission set luckperms.* true");
	}
}
