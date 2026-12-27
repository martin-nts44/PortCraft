package portcraft.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Un serveur dont « server-ip » est vide écoute sur tout le réseau : quelqu'un du même Wi-Fi peut y entrer sans demander l'accord de
 * l'hôte. Les serveurs créés par Portcraft se limitent à ce PC ; pour celui que le joueur avait déjà, c'est à lui de choisir, une fois.
 * Lit et écrit des fichiers : hors du fil du jeu.
 */
public final class Exposure {
	static final String FILE = "portcraft-reseau.txt";

	private static final String KEY = "server-ip";
	private static final String HERE = "127.0.0.1";
	private static final String NOTE = "# Le joueur a choisi de laisser ce serveur ouvert au reseau. Sans ce fichier, Portcraft lui reposera la question.\n";

	private Exposure() {
	}

	/** Vrai si ce serveur est ouvert à tout le réseau sans que le joueur l'ait choisi devant Portcraft. */
	public static boolean undecided(SavedServer server) throws IOException {
		if (server.created() || Files.exists(note(server))) return false;
		String address = ServerProperties.load(server.directory()).get(KEY);
		return address == null || address.isBlank();
	}

	/** Le réglage suffit à retenir ce choix. L'ancien fichier est gardé à côté, comme pour tout autre réglage. */
	public static void limit(SavedServer server) throws IOException {
		SettingsFile.of(server.directory()).write(Map.of(KEY, HERE), () -> false);
	}

	public static void allow(SavedServer server) throws IOException {
		Files.writeString(note(server), NOTE);
	}

	private static Path note(SavedServer server) {
		return server.directory().resolve(FILE);
	}
}
