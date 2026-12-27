package portcraft.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * Le server.properties d'un serveur qui tourne peut-être.
 *
 * <p>Un serveur en marche garde ses réglages en mémoire et réécrit parfois tout le fichier, par exemple après « /whitelist on » : ce que
 * le joueur a changé entre-temps serait effacé. Ses changements sont donc retenus ici, et remis dans le fichier jusqu'à l'arrêt.
 */
public final class SettingsFile {
	private static final String FILE = "server.properties";
	private static final Duration PAUSE = Duration.ofMillis(500);
	/** Le serveur vide le fichier avant de le remplir : on ne le lit qu'une fois au repos. */
	private static final Duration QUIET = Duration.ofMillis(60);
	private static final int TRIALS = 20;

	private static final Map<Path, SettingsFile> ALL = new ConcurrentHashMap<>();

	private final Path directory;
	private final Duration pause;
	/** Les changements que le serveur en marche ne connaît pas, par clé. */
	private final Map<String, Kept> kept = new HashMap<>();
	/** Le fichier tel que nous l'avons laissé : s'il diffère, quelqu'un d'autre l'a réécrit. L'heure seule est trop peu précise. */
	private FileTime ours;
	private byte[] content;
	private Thread watcher;

	/** @param before la valeur que le serveur a en mémoire ; {@code null} : clé absente */
	private record Kept(String before, String after) {
	}

	SettingsFile(Path directory, Duration pause) {
		this.directory = directory;
		this.pause = pause;
	}

	/** Toujours le même objet pour un même dossier : ce qu'il retient survit à la fermeture d'un écran. */
	public static SettingsFile of(Path directory) {
		return ALL.computeIfAbsent(directory.toAbsolutePath().normalize(), folder -> new SettingsFile(folder, PAUSE));
	}

	public Path path() {
		return directory.resolve(FILE);
	}

	/** Lit le fichier. Attend un peu si le serveur est en train de l'écrire : jamais sur le fil du jeu. */
	public synchronized ServerProperties read() throws IOException {
		for (int trial = 1;; trial++) {
			FileTime time = time();
			boolean fresh = time != null && !time.equals(ours) && Math.abs(System.currentTimeMillis() - time.toMillis()) < QUIET.toMillis();
			if (!fresh || trial == TRIALS) {
				ServerProperties properties = ServerProperties.load(directory);
				if (Objects.equals(time, time()) || trial == TRIALS) return properties;
			}
			sleep(QUIET);
		}
	}

	/**
	 * Enregistre des changements, sans toucher aux autres réglages.
	 *
	 * @param changes la nouvelle valeur de chaque clé ; {@code null} pour retirer la clé
	 * @param running vrai tant que le serveur tourne
	 */
	public synchronized void write(Map<String, String> changes, BooleanSupplier running) throws IOException {
		boolean alive = running.getAsBoolean();
		restore();
		ServerProperties properties = read();
		Map<String, Kept> added = new HashMap<>();
		changes.forEach((key, value) -> {
			Kept earlier = kept.get(key);
			added.put(key, new Kept(earlier == null ? properties.get(key) : earlier.before, value));
			put(properties, key, value);
		});
		save(properties);
		if (!alive) return;
		kept.putAll(added);
		kept.values().removeIf(change -> Objects.equals(change.before, change.after));
		if (watcher == null && !kept.isEmpty()) {
			watcher = Thread.ofPlatform().daemon().name("portcraft-reglages").unstarted(() -> watch(running));
			watcher.start();
		}
	}

	private static void put(ServerProperties properties, String key, String value) {
		if (value == null) properties.remove(key);
		else properties.set(key, value);
	}

	private void save(ServerProperties properties) throws IOException {
		if (properties.changed()) properties.save();
		content = Files.exists(path()) ? Files.readAllBytes(path()) : null;
		ours = time();
	}

	private boolean untouched() throws IOException {
		return Objects.equals(ours, time()) && (ours == null || Arrays.equals(content, Files.readAllBytes(path())));
	}

	private void watch(BooleanSupplier running) {
		int failures = 0;
		while (true) {
			sleep(pause);
			// Demandé avant de regarder le fichier : une dernière vérification suit toujours l'arrêt.
			boolean over = !running.getAsBoolean();
			synchronized (this) {
				try {
					restore();
				} catch (IOException e) {
					// Le fichier est occupé : on réessaie un peu plus tard, sans insister après l'arrêt.
					if (!over || ++failures < TRIALS) continue;
				}
				if (!over && !kept.isEmpty()) continue;
				kept.clear();
				watcher = null;
				return;
			}
		}
	}

	/** Remet les changements que le serveur a effacés en réécrivant le fichier. */
	private void restore() throws IOException {
		if (kept.isEmpty() || untouched()) return;
		ServerProperties properties = read();
		for (Iterator<Map.Entry<String, Kept>> all = kept.entrySet().iterator(); all.hasNext();) {
			Map.Entry<String, Kept> change = all.next();
			String before = change.getValue().before;
			String after = change.getValue().after;
			String now = properties.get(change.getKey());
			// Une clé absente a été complétée par le serveur avec sa valeur par défaut.
			boolean erased = !Objects.equals(now, after) && (before == null || before.equals(now));
			if (erased) put(properties, change.getKey(), after);
			// Le serveur connaît maintenant notre valeur, ou quelqu'un en a choisi une autre depuis : c'est la sienne qui compte.
			else all.remove();
		}
		save(properties);
	}

	private FileTime time() throws IOException {
		return Files.exists(path()) ? Files.getLastModifiedTime(path()) : null;
	}

	private static void sleep(Duration time) {
		try {
			Thread.sleep(time);
		} catch (InterruptedException e) {
			// Ces fils ne sont jamais interrompus : rien à prévoir.
			Thread.currentThread().interrupt();
		}
	}
}
