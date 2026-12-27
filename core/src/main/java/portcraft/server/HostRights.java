package portcraft.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Les droits de l'hôte sur son propre serveur, donnés par la console. Un petit fichier dans le dossier du serveur retient ce qui l'a
 * déjà été : si l'hôte les retire ensuite, Portcraft ne les rend pas au démarrage suivant. Lit des fichiers : hors du fil du jeu.
 */
public final class HostRights {
	static final String FILE = "portcraft-droits.txt";

	private static final String NOTE = "# Droits deja donnes a l'hote par Portcraft. Sans ce fichier, ils le seront de nouveau.";
	private static final String OPERATOR = "operateur";
	private static final String LUCKPERMS = "luckperms";

	private HostRights() {
	}

	/** Faux pour un pseudo que la console pourrait mal comprendre : il ne doit pas lui être envoyé. */
	public static boolean accepts(String name) {
		return name.matches("[A-Za-z0-9_]{1,16}");
	}

	/** Les commandes à envoyer au serveur prêt, sans celles d'une fois précédente. Les note comme données. */
	public static List<String> missing(SavedServer server, UUID account, String name) throws IOException {
		Path file = server.directory().resolve(FILE);
		Set<String> given = new TreeSet<>();
		if (Files.exists(file)) given.addAll(Files.readAllLines(file));
		List<String> commands = all(server, account, name).stream().filter(command -> !given.contains(rightOf(command))).toList();
		if (commands.isEmpty()) return commands;
		given.add(NOTE);
		for (String command : commands) given.add(rightOf(command));
		Files.write(file, given);
		return commands;
	}

	/** Toutes les commandes, même si elles ont déjà été envoyées. */
	public static List<String> all(SavedServer server, UUID account, String name) throws IOException {
		if (!accepts(name)) throw new IllegalArgumentException("pseudo refusé");
		return LuckPerms.installed(server) ? LuckPerms.makeOwner(seenBy(server, account, name), name) : List.of("op " + name);
	}

	private static String rightOf(String command) {
		return command.startsWith("op ") ? OPERATOR : LUCKPERMS;
	}

	/** Un serveur qui ne vérifie pas les comptes en invente l'identifiant d'après le pseudo. */
	private static UUID seenBy(SavedServer server, UUID account, String name) throws IOException {
		boolean verified = !"false".equalsIgnoreCase(ServerProperties.load(server.directory()).get("online-mode"));
		return verified ? account : UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
	}
}
