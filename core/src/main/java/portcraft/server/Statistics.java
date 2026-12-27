package portcraft.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Les statistiques d'usage que Paper et beaucoup de plugins envoient à bStats : un même fichier les règle toutes.
 * Lit et écrit des fichiers : hors du fil du jeu.
 */
public final class Statistics {
	private static final Pattern ENABLED = Pattern.compile("(?m)^enabled[ \\t]*:[ \\t]*([^\\s#]*).*$");

	private Statistics() {
	}

	/** Sans ce réglage, elles partent. */
	public static boolean sent(SavedServer server) throws IOException {
		Path file = file(server);
		if (!Files.exists(file)) return true;
		Matcher setting = ENABLED.matcher(Files.readString(file));
		return !setting.find() || !"false".equalsIgnoreCase(setting.group(1));
	}

	/** Le serveur doit être arrêté : il ne lit ce fichier qu'à son démarrage. Le reste du fichier est gardé. */
	public static void send(SavedServer server, boolean sent) throws IOException {
		Path file = file(server);
		String content = Files.exists(file) ? Files.readString(file) : "";
		String line = "enabled: " + sent;
		Matcher setting = ENABLED.matcher(content);
		String changed = setting.find() ? content.substring(0, setting.start()) + line + content.substring(setting.end()) : line + "\n" + content;
		ServerBook.replace(file, changed.getBytes(StandardCharsets.UTF_8));
	}

	private static Path file(SavedServer server) {
		return server.plugins().resolve("bStats").resolve("config.yml");
	}
}
