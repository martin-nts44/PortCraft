package portcraft.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import portcraft.server.ServerException.Reason;

/**
 * La console d'un serveur : garde les dernières lignes et comprend ce qu'elles annoncent.
 *
 * <p>Ce qu'un joueur écrit passe aussi par ici. Chaque motif est donc cherché au tout début d'un message, là où un joueur ne peut
 * rien mettre (son pseudo vient avant), et seulement tant qu'il a un sens.
 */
final class ServerLog {
	/** Ce qu'une ligne vient d'annoncer. */
	enum News { NOTHING, DONE, STOPPING }

	static final int KEPT = 500;
	static final int LONGEST = 500;
	/** Avant d'ôter les couleurs. Un programme qui n'irait jamais à la ligne ne doit pas remplir la mémoire du jeu. */
	private static final int LONGEST_RAW = 4 * LONGEST;
	private static final int LAST_WORDS = 5;
	/** Au-delà, une erreur est trop ancienne pour expliquer l'arrêt. */
	private static final int RECENT = 200;

	private static final Pattern STYLE = Pattern.compile(
			"\u001B(?:\\[[0-?]*[ -/]*[@-~]|][^\u0007\u001B]*(?:\u0007|\u001B\\\\)?|[ -/]*[0-~])|§[0-9A-FK-ORXa-fk-orx]");
	private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cc}\\p{Cf}]");
	/** « [12:34:56] [Server thread/INFO]: », « [12:34:56 INFO]: » chez Paper, « [12:34:56] [Server thread/INFO] [minecraft/…]: » chez NeoForge. */
	private static final Pattern PREFIX = Pattern.compile(
			"\\[[^\\[\\]]*\\d\\d:\\d\\d:\\d\\d[^\\[\\]]*](?: (?:\\[[^\\[\\]]*]|\\([^()]*\\))){0,2}:? ");
	private static final Pattern SERIOUS = Pattern.compile("(?:ERROR|FATAL)]");

	private static final String CAUSE = "(?:Caused by: |Exception in thread \"[^\"]*\" )?";
	/** Paper annonce d'abord « Done preparing level », bien avant d'être prêt. */
	private static final Pattern DONE = Pattern.compile("Done \\([\\d.,]+ ?m?s\\)!");
	private static final Pattern SPAWN = Pattern.compile("Preparing spawn area: (\\d{1,3})%");
	private static final Pattern MEMORY = Pattern.compile("(?:Error: )?Could not reserve enough space|Invalid maximum heap size"
			+ "|# There is insufficient memory for the Java Runtime|(?:Terminating due to |Aborting due to |" + CAUSE + ")java\\.lang\\.OutOfMemoryError");
	private static final Pattern OLD_JAVA = Pattern.compile(
			CAUSE + "java\\.lang\\.UnsupportedClassVersionError|[\\w. ]+ requires running the server with Java \\d");
	private static final Pattern PORT_TAKEN = Pattern.compile(
			"\\*{4} FAILED TO BIND TO PORT|" + CAUSE + "[\\w.$]+Exception: (?:.*: )?Address already in use");
	/** Le port n'y est pour rien : c'est l'adresse « server-ip » qui n'est pas à ce PC. */
	private static final Pattern WRONG_ADDRESS = Pattern.compile("The exception was: .*Cannot assign requested address");
	private static final Pattern LOCKED = Pattern.compile(CAUSE + "[\\w.$]+: .*session\\.lock: already locked");
	private static final Pattern TOO_NEW = Pattern.compile("This world was created by an incompatible version"
			+ "|" + CAUSE + "[\\w.$]+: Server attempted to load chunk saved with newer version of minecraft");
	private static final Pattern CRASH = Pattern.compile("Encountered an unexpected exception|This crash report has been saved to: "
			+ "|Failed to start the minecraft server|Uncaught exception in server thread");
	private static final Pattern TROUBLE = Pattern.compile(CAUSE + "[\\w.$]*(?:Exception|Error)\\b.*");
	private static final Pattern STACK = Pattern.compile("\\s+(?:at .*|\\.\\.\\. \\d+ .*)");

	private final Deque<String> lines = new ArrayDeque<>();
	private volatile int version;
	private volatile int percent = -1;
	private boolean begun;
	private boolean done;
	private boolean crashed;
	private ServerException problem;

	/** Lit jusqu'à la fin. Le serveur se bloquerait si personne ne lisait ce qu'il écrit. */
	void read(InputStream in, Consumer<News> listener) throws IOException {
		Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8);
		char[] buffer = new char[8192];
		StringBuilder line = new StringBuilder();
		int count;
		while ((count = reader.read(buffer)) >= 0) {
			for (int i = 0; i < count; i++) {
				char c = buffer[i];
				if (c == '\n' || c == '\r') {
					listener.accept(add(line.toString()));
					line.setLength(0);
				} else if (line.length() < LONGEST_RAW) {
					line.append(c);
				}
			}
		}
		listener.accept(add(line.toString()));
	}

	synchronized News add(String raw) {
		String line = clean(raw);
		if (line.isBlank()) return News.NOTHING;
		if (lines.size() == KEPT) lines.removeFirst();
		lines.addLast(line);
		version++;
		Matcher prefix = PREFIX.matcher(line);
		return prefix.lookingAt() ? logged(line.substring(prefix.end()), line) : bare(line.strip());
	}

	/** Sans couleurs ni caractères invisibles, et pas trop longue. */
	private static String clean(String raw) {
		String line = STYLE.matcher(raw).replaceAll("").replace("\t", "    ");
		line = INVISIBLE.matcher(line).replaceAll("").stripTrailing();
		if (line.length() <= LONGEST) return line;
		int end = LONGEST - 1;
		return line.substring(0, Character.isHighSurrogate(line.charAt(end - 1)) ? end - 1 : end) + "…";
	}

	/** Un message du journal, sans son préfixe. */
	private News logged(String message, String line) {
		if (CRASH.matcher(message).lookingAt()) crashed = true;
		if (done) {
			bare(message);
			return message.equals("Stopping server") ? News.STOPPING : News.NOTHING;
		}
		if (DONE.matcher(message).lookingAt()) {
			done = true;
			// Ce qui a gêné le démarrage ne l'a pas empêché.
			problem = null;
			return News.DONE;
		}
		Matcher spawn = SPAWN.matcher(message);
		if (spawn.lookingAt()) percent = Math.min(100, Integer.parseInt(spawn.group(1)));
		else if (message.startsWith("Starting minecraft server version")) begun = true;
		else if (message.startsWith("You need to agree to the EULA")) problem = new ServerException(Reason.EULA, message);
		else if (WRONG_ADDRESS.matcher(message).lookingAt()) problem = new ServerException(Reason.CRASHED, line);
		else return bare(message);
		return News.NOTHING;
	}

	/** Une ligne écrite par Java lui-même ou le détail d'une erreur. Paper leur donne parfois un préfixe. */
	private News bare(String message) {
		Reason reason = null;
		if (MEMORY.matcher(message).lookingAt()) reason = Reason.MEMORY;
		else if (TOO_NEW.matcher(message).lookingAt()) reason = Reason.WORLD_TOO_NEW;
		// Une fois le jeu lancé, c'est un plugin ou un mod qui demande un autre Java, pas le serveur.
		else if (!begun && OLD_JAVA.matcher(message).lookingAt()) reason = Reason.JAVA_TOO_OLD;
		else if (!done && PORT_TAKEN.matcher(message).lookingAt()) reason = Reason.PORT_IN_USE;
		else if (!done && LOCKED.matcher(message).lookingAt()) reason = Reason.WORLD_IN_USE;
		if (reason != null) problem = new ServerException(reason, message);
		return News.NOTHING;
	}

	synchronized List<String> lines() {
		return List.copyOf(lines);
	}

	int version() {
		return version;
	}

	int percent() {
		return percent;
	}

	/** Vrai si le serveur a fini de démarrer. */
	synchronized boolean done() {
		return done;
	}

	/** Vrai si le jeu a rencontré une erreur fatale. Il peut finir malgré cela avec le code 0. */
	synchronized boolean crashed() {
		return crashed;
	}

	/** La raison précise d'un arrêt, ou {@code null} si aucune ligne n'en donne. */
	synchronized ServerException problem() {
		return problem;
	}

	/** Les dernières erreurs récentes, sinon les toutes dernières lignes. */
	synchronized String lastWords() {
		List<String> errors = new ArrayList<>();
		List<String> others = new ArrayList<>();
		Iterator<String> backwards = lines.descendingIterator();
		for (int i = 0; i < RECENT && backwards.hasNext() && errors.size() < LAST_WORDS; i++) {
			String line = backwards.next();
			if (STACK.matcher(line).matches()) continue;
			Matcher prefix = PREFIX.matcher(line);
			boolean serious = prefix.lookingAt() ? SERIOUS.matcher(prefix.group()).find() : TROUBLE.matcher(line).matches();
			if (serious) errors.add(line);
			else if (others.size() < LAST_WORDS) others.add(line);
		}
		return String.join("\n", (errors.isEmpty() ? others : errors).reversed());
	}
}
