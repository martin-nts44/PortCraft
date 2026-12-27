package portcraft.server;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import portcraft.server.ServerException.Reason;

/** L'installateur officiel d'un serveur, exécuté sans fenêtre dans un programme à part. */
final class SetupProcess {
	/** Assez pour les installateurs actuels, et peu pour un PC où le jeu tourne aussi. */
	private static final String MEMORY = "-Xmx512m";
	/** Ces variables changeraient les réglages de Java, voire le programme qu'il exécute. */
	private static final List<String> FOREIGN = List.of("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS", "CLASSPATH");
	/** Celui de NeoForge affiche les adresses des sites. Le journal du jeu n'en reçoit jamais. */
	private static final Pattern IP_ADDRESS = Pattern.compile("(?i)\\d+(\\.\\d+){3}|\\b[0-9a-f]{0,4}(:[0-9a-f]{0,4}){3,}");
	private static final int MAX_LINE = 400;
	private static final long POLL = 100;
	private static final long END_OF_OUTPUT = 2_000;
	private static final long KILL_SECONDS = 5;

	private final Process process;
	private final Consumer<String> listener;
	/** Écrits par le fil qui lit la sortie. Jamais plus d'une ligne chacun : la sortie peut être très longue. */
	private volatile Reason reason;
	private volatile String clue = "";

	private SetupProcess(Process process, Consumer<String> listener) {
		this.process = process;
		this.listener = listener;
	}

	/**
	 * Exécute l'installateur depuis son propre dossier et attend sa fin.
	 *
	 * @param expected fichier qui prouve que tout s'est bien passé
	 * @param limit au-delà, l'installateur est considéré comme bloqué
	 * @param listener reçoit chaque ligne affichée, sur un autre fil
	 */
	static void run(Path java, Path jar, List<String> arguments, Path expected, Duration limit, Progress progress, Consumer<String> listener)
			throws ServerException {
		Path directory = jar.toAbsolutePath().getParent();
		// Des chemins relatifs : sous Windows, Java perd certains caractères des chemins passés en argument.
		List<String> command = new ArrayList<>(List.of(java.toString(), MEMORY, "-XX:+UseSerialGC", "-Djava.awt.headless=true",
				"-Djava.io.tmpdir=.", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-jar", jar.getFileName().toString()));
		command.addAll(arguments);
		ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true);
		builder.environment().keySet().removeIf(name -> FOREIGN.contains(name.toUpperCase(Locale.ROOT)));
		try {
			new SetupProcess(builder.start(), listener).await(expected, limit, progress);
		} catch (ServerException e) {
			throw e;
		} catch (IOException e) {
			throw new ServerException(Reason.FILES, "l'installateur ne démarre pas : " + e.getMessage(), e);
		}
	}

	private void await(Path expected, Duration limit, Progress progress) throws ServerException {
		// Si le jeu se ferme, rien ne doit continuer sans lui.
		Thread hook = new Thread(this::kill, "portcraft-arret");
		Runtime.getRuntime().addShutdownHook(hook);
		try {
			Thread reader = Thread.ofPlatform().daemon().name("portcraft-installation").start(this::read);
			long start = System.nanoTime();
			while (!process.waitFor(POLL, TimeUnit.MILLISECONDS)) {
				progress.check();
				if (System.nanoTime() - start > limit.toNanos()) {
					throw new ServerException(Reason.INSTALL_FAILED, "l'installateur ne répond plus : " + clue);
				}
			}
			reader.join(END_OF_OUTPUT);
			if (process.exitValue() != 0 || !Files.isRegularFile(expected)) {
				throw new ServerException(reason == null ? Reason.INSTALL_FAILED : reason, "l'installateur a échoué : " + clue);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new ServerException(Reason.CANCELLED, "annulé", e);
		} finally {
			kill();
			try {
				Runtime.getRuntime().removeShutdownHook(hook);
			} catch (IllegalStateException ignored) {
				// Le jeu est déjà en train de se fermer.
			}
		}
	}

	/** Lit la sortie en continu, sinon le programme finirait par se bloquer. */
	private void read() {
		try (Reader in = new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8)) {
			char[] buffer = new char[4096];
			StringBuilder line = new StringBuilder();
			int read;
			while ((read = in.read(buffer)) >= 0) {
				for (int i = 0; i < read; i++) {
					if (buffer[i] == '\n') {
						line(line.toString().strip());
						line.setLength(0);
					} else if (line.length() < MAX_LINE) {
						line.append(buffer[i]);
					}
				}
			}
			line(line.toString().strip());
		} catch (IOException ignored) {
			// Le programme s'est arrêté.
		}
	}

	private void line(String line) {
		if (line.isEmpty()) return;
		listener.accept(line);
		if (reason != null) return;
		reason = reason(line);
		clue = IP_ADDRESS.matcher(line).replaceAll("…");
	}

	/** Les échecs que l'on sait expliquer au joueur, ou {@code null}. */
	private static Reason reason(String line) {
		String text = line.toLowerCase(Locale.ROOT);
		if (Stream.of("outofmemoryerror", "insufficient memory", "could not reserve enough space").anyMatch(text::contains)) return Reason.MEMORY;
		if (Stream.of("no space left", "not enough space", "espace insuffisant").anyMatch(text::contains)) return Reason.DISK_FULL;
		if (Stream.of("invalid checksum", "failed to validate").anyMatch(text::contains)) return Reason.CHECKSUM_MISMATCH;
		if (text.contains("unsupportedclassversionerror")) return Reason.JAVA_TOO_OLD;
		// Les pannes de réseau que Java nomme lui-même : un de ses téléchargements a échoué.
		return Stream.of("unknownhostexception", "connectexception", "noroutetohostexception", "timeoutexception", "connection reset")
				.anyMatch(text::contains) ? Reason.NETWORK : null;
	}

	/** Arrête le programme et ceux qu'il a lancés, puis attend qu'ils aient rendu leurs fichiers. Sans effet s'il est déjà terminé. */
	private void kill() {
		// La liste d'abord : une fois leur parent arrêté, ses enfants ne se retrouvent plus.
		List<ProcessHandle> family = Stream.concat(Stream.of(process.toHandle()), process.descendants()).toList();
		family.forEach(ProcessHandle::destroyForcibly);
		CompletableFuture.allOf(family.stream().map(ProcessHandle::onExit).toArray(CompletableFuture[]::new))
				.completeOnTimeout(null, KILL_SECONDS, TimeUnit.SECONDS).join();
	}
}
