package portcraft.server;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Proxy;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import portcraft.agent.AgentJar;
import portcraft.core.HostGate;
import portcraft.server.ServerException.Reason;

/**
 * Un serveur lancé depuis le jeu, du clic sur « Démarrer » jusqu'à son arrêt. L'interface lit {@link #phase()} quand elle veut.
 *
 * <p>Le serveur survit à la fermeture du jeu, le temps d'enregistrer le monde : {@link portcraft.agent.StopAtEnd} l'arrête alors de
 * lui-même. Rien ici ne le coupe brutalement, sauf {@link #kill()}.
 */
public final class RunningServer {
	/** Dans l'ordre : un serveur ne revient jamais à une phase précédente. */
	public enum Phase { STARTING, READY, STOPPING, STOPPED, FAILED }

	private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
	/** Toujours 127.0.0.1 : sous NeoForge, getLoopbackAddress() donne ::1, où beaucoup de serveurs n'écoutent pas. */
	private static final InetAddress HERE = HostGate.THIS_PC;
	private static final int DEFAULT_PORT = 25565;
	/** Au départ seulement : Java en prend davantage au besoin, et la rend moins volontiers. */
	private static final int FIRST_MEMORY = 512;
	/** Ces variables ajouteraient des options à notre insu, ou feraient revenir les couleurs. */
	private static final Set<String> UNWANTED = Set.of("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS", "CLASSPATH", "WT_SESSION");
	/**
	 * Une console sans couleurs, en UTF-8, qui lit bien {@code System.in} et n'ouvre aucune fenêtre. Des propriétés plutôt que
	 * « --nojline », que seuls Paper et Spigot connaissent : ailleurs, le serveur refuserait de démarrer.
	 */
	private static final List<String> CONSOLE = List.of("-Dfile.encoding=UTF-8", "-Dstdin.encoding=UTF-8", "-Dstdout.encoding=UTF-8",
			"-Dstderr.encoding=UTF-8", "-Dterminal.jline=false", "-Dterminal.ansi=false", "-Djline.terminal=jline.UnsupportedTerminal",
			"-Dnet.kyori.ansi.colorLevel=none", "-Djava.awt.headless=true");

	/** L'alphabet dans lequel Java reçoit ses options. Sous Windows, il ne contient que les lettres de la langue du PC. */
	private static final Charset OPTIONS = Charset.forName(System.getProperty("sun.jnu.encoding", ""), Charset.defaultCharset());
	private static final String NEAR_AGENT = "portcraft-arret.jar";
	private static final String FROM_HERE = "./";

	private static final int CONNECT_TIMEOUT = 250;
	private static final long PORT_PAUSE = 100;
	private static final Duration PORT_RELEASE = Duration.ofSeconds(2);
	/** Les dernières lignes expliquent souvent l'arrêt. Un programme lancé par le serveur peut pourtant garder sa sortie ouverte. */
	private static final Duration LAST_LINES = Duration.ofSeconds(2);
	/** Certains systèmes arrondissent l'heure de départ d'un programme. */
	private static final long SAME_START = 2_000;
	private static final long CUT_SECONDS = 5;

	/** Les serveurs de ce jeu, du clic à l'arrêt : deux clics rapides n'en lancent pas deux dans le même monde. */
	private static final Set<String> BUSY = ConcurrentHashMap.newKeySet();

	/** Ce que son server.properties dit de l'endroit où il écoute et de son monde. */
	private record Settings(int port, InetAddress address, String world) {
		/** Comme Minecraft : ce qui manque ou ne se lit pas prend sa valeur par défaut. */
		static Settings of(Path directory) {
			try {
				ServerProperties properties = ServerProperties.load(directory);
				String world = properties.get("level-name");
				return new Settings(number(properties.get("server-port")), address(properties.get("server-ip")), world == null ? "world" : world);
			} catch (IOException e) {
				return new Settings(DEFAULT_PORT, HERE, "world");
			}
		}

		private static int number(String text) {
			try {
				return Integer.parseInt(text);
			} catch (NumberFormatException e) {
				return DEFAULT_PORT;
			}
		}

		/** S'il écoute partout, il répond aussi ici. */
		private static InetAddress address(String text) {
			if (text == null || text.isBlank()) return HERE;
			try {
				InetAddress address = InetAddress.getByName(text.strip());
				return address.isAnyLocalAddress() ? HERE : address;
			} catch (UnknownHostException e) {
				return HERE;
			}
		}
	}

	private final SavedServer server;
	private final Path java;
	private final Path work;
	private final ServerLog log = new ServerLog();
	private final BlockingQueue<String> commands = new LinkedBlockingQueue<>();

	private volatile Phase phase = Phase.STARTING;
	private volatile ServerException failure;
	private volatile Process process;
	private volatile int port = DEFAULT_PORT;
	private volatile InetAddress address = HERE;
	/** L'arrêt a été demandé d'ici. */
	private volatile boolean asked;
	private volatile boolean killed;
	private volatile boolean saved;

	private RunningServer(SavedServer server, Path java, Path work) {
		this.server = server;
		this.java = java;
		this.work = work;
	}

	/** Le Java de ce jeu, le même que celui dont a besoin un serveur de la même version. */
	public static Path java() {
		Path folder = Path.of(System.getProperty("java.home"), "bin");
		if (!WINDOWS) return folder.resolve("java");
		Path program = folder.resolve("java.exe");
		// Certains lanceurs livrent un Java réduit au jeu, sans version pour console.
		return Files.isRegularFile(program) ? program : folder.resolve("javaw.exe");
	}

	/**
	 * Lance le serveur en arrière-plan, sur le port de son server.properties. Rend la main aussitôt.
	 *
	 * @param work dossier de Portcraft, pour ses propres fichiers
	 */
	public static RunningServer start(SavedServer server, Path java, Path work) {
		RunningServer running = new RunningServer(server, java, work);
		background("portcraft-serveur", running::run);
		return running;
	}

	/**
	 * Vrai si ce serveur, lancé par Portcraft, tourne encore : il finit d'enregistrer son monde après la fermeture du jeu, ou un autre
	 * jeu ouvert s'en occupe. Lit un fichier : à appeler hors du fil du jeu.
	 */
	public static boolean stillRunning(SavedServer server, Path work) {
		return leftover(server, work).isPresent();
	}

	/**
	 * Coupe sans enregistrer un serveur que ce jeu ne suit pas, voir {@link #stillRunning} : seulement s'il reste bloqué et que le joueur
	 * le demande. Attend sa fin : à appeler hors du fil du jeu.
	 */
	public static void killLeftover(SavedServer server, Path work) {
		leftover(server, work).ifPresent(program -> {
			List<ProcessHandle> family = cut(program);
			CompletableFuture.allOf(family.stream().map(ProcessHandle::onExit).toArray(CompletableFuture[]::new))
					.completeOnTimeout(null, CUT_SECONDS, TimeUnit.SECONDS).join();
		});
	}

	/** Le programme noté au lancement de ce serveur, s'il tourne encore et que c'est bien lui. */
	private static Optional<ProcessHandle> leftover(SavedServer server, Path work) {
		try {
			List<String> note = Files.readAllLines(note(server, work));
			long started = Long.parseLong(note.get(1));
			return ProcessHandle.of(Long.parseLong(note.get(0))).filter(ProcessHandle::isAlive).filter(program -> isServer(program.info(), started));
		} catch (IOException | RuntimeException e) {
			// Rien de noté, ou une note abîmée.
			return Optional.empty();
		}
	}

	/** Un numéro de programme resservira à un autre : l'heure de départ les distingue. */
	private static boolean isServer(ProcessHandle.Info info, long started) {
		return info.startInstant().filter(start -> Math.abs(start.toEpochMilli() - started) < SAME_START).isPresent()
				&& info.command().map(RunningServer::isJava).orElse(true);
	}

	/** La liste d'abord : une fois leur parent arrêté, les programmes qu'il a lancés ne se retrouvent plus. */
	private static List<ProcessHandle> cut(ProcessHandle program) {
		List<ProcessHandle> family = Stream.concat(Stream.of(program), program.descendants()).toList();
		family.forEach(ProcessHandle::destroyForcibly);
		return family;
	}

	/**
	 * Ce que Java ne saurait pas lire parmi ce qu'il faut lui donner pour lancer ce serveur, comme « サーバー.jar » sur un Windows
	 * français, ou {@code null}. Le nom du dossier n'a pas d'importance : le serveur y est déjà.
	 */
	public static String unreadable(SavedServer server) {
		return Stream.concat(server.launch().jvm().stream(), program(server.launch()).stream())
				.filter(text -> !readable(text) || text.endsWith(".jar") && text.contains(File.pathSeparator)).findFirst()
				.map(text -> text.startsWith(FROM_HERE) ? text.substring(FROM_HERE.length()) : text).orElse(null);
	}

	private static boolean readable(String text) {
		return OPTIONS.newEncoder().canEncode(text);
	}

	/** Java prendrait un nom qui commence par « @ » ou « - » pour tout autre chose qu'un fichier. */
	private static List<String> program(Launch launch) {
		List<String> program = new ArrayList<>(launch.program());
		int jar = program.indexOf("-jar") + 1;
		if (jar > 0 && jar < program.size() && !new File(program.get(jar)).isAbsolute()) program.set(jar, FROM_HERE + program.get(jar));
		return program;
	}

	private static boolean isJava(String program) {
		return Path.of(program).getFileName().toString().toLowerCase(Locale.ROOT).startsWith("java");
	}

	private static Path note(SavedServer server, Path work) {
		return work.resolve("server-" + server.id() + ".pid");
	}

	private static Thread background(String name, Runnable task) {
		return Thread.ofPlatform().daemon().name(name).start(task);
	}

	// ---- La vie du serveur ----

	private void run() {
		ServerException outcome;
		if (BUSY.add(server.id())) {
			try {
				outcome = live();
			} catch (ServerException e) {
				outcome = e;
			} catch (IOException | InterruptedException | RuntimeException | LinkageError e) {
				outcome = new ServerException(Reason.FILES, e.toString(), e);
			} finally {
				BUSY.remove(server.id());
			}
		} else {
			outcome = new ServerException(Reason.WORLD_IN_USE, "déjà lancé par ce jeu");
		}
		saved = outcome == null && process != null && !killed;
		// Un arrêt voulu n'est jamais un échec, quelle que soit la façon dont il finit.
		if (asked) outcome = null;
		// En dernier : dès que cette phase se voit, le serveur peut être relancé.
		failure = outcome;
		advance(outcome == null ? Phase.STOPPED : Phase.FAILED);
	}

	/** Renvoie la raison de l'échec, ou {@code null} si le serveur s'est arrêté normalement. */
	private ServerException live() throws IOException, InterruptedException {
		Path directory = server.directory();
		check(directory);
		Settings settings = Settings.of(directory);
		boolean usable = settings.port > 0 && settings.port <= 0xFFFF;
		address = settings.address;
		// Avec « server-port=0 », le serveur choisirait un port sans le dire à personne.
		port = usable ? settings.port : freePort();
		if (!awaitFreePort()) throw new ServerException(Reason.PORT_IN_USE, "port " + port);
		ProcessBuilder builder = new ProcessBuilder(command(agent(), usable));
		builder.directory(directory.toFile()).redirectErrorStream(true);
		builder.environment().keySet().removeIf(name -> UNWANTED.contains(name.toUpperCase(Locale.ROOT)));
		if (asked) return null;

		Process started = builder.start();
		process = started;
		if (killed) started.destroyForcibly();
		writeNote(started);
		Thread listener = background("portcraft-journal", () -> listen(started));
		Thread writer = background("portcraft-commandes", () -> write(started));
		int code = started.waitFor();
		listener.join(LAST_LINES);
		writer.interrupt();
		eraseNote();
		return outcome(code, settings.world);
	}

	private void check(Path directory) throws ServerException {
		if (!Files.isDirectory(directory)) throw new ServerException(Reason.FILES, "dossier introuvable : " + directory);
		// Paper et ses proches s'arrêtent alors aussitôt, sans même un code d'erreur.
		if (Setup.refuses(directory, server.kind())) {
			throw new ServerException(Reason.FILES, "ce serveur refuse un dossier dont le chemin contient « ! » ou « + » : " + directory);
		}
		String odd = unreadable(server);
		if (odd != null) throw new ServerException(Reason.FILES, "le nom « " + odd + " » contient des caractères que Java ne sait pas lire sur ce PC");
		if (!Eula.accepted(directory)) throw new ServerException(Reason.EULA, "eula.txt");
		if (stillRunning(server, work)) throw new ServerException(Reason.WORLD_IN_USE, "ce serveur n'a pas fini de s'arrêter");
	}

	/** Java coupe cette option au premier « = ». Le dossier du serveur est toujours sûr : c'est de là qu'il démarre, un nom suffit. */
	private String agent() throws IOException {
		String folder = work.toAbsolutePath().toString();
		if (readable(folder) && !folder.contains("=")) return AgentJar.install(work).toString();
		AgentJar.installAs(server.directory().resolve(NEAR_AGENT));
		return NEAR_AGENT;
	}

	private List<String> command(String agent, boolean usablePort) {
		List<String> command = new ArrayList<>();
		command.add(java.toString());
		command.addAll(server.launch().jvm());
		// Après les options du dossier : Java retient la dernière valeur donnée. Un « -Xms » plus grand que « -Xmx » l'empêcherait de démarrer.
		command.add("-Xms" + Math.min(FIRST_MEMORY, server.memoryMb()) + "m");
		command.add("-Xmx" + server.memoryMb() + "m");
		command.add("-javaagent:" + agent);
		command.addAll(CONSOLE);
		List<String> program = program(server.launch());
		command.addAll(program);
		if (Collections.disjoint(program, List.of("nogui", "--nogui"))) command.add("nogui");
		if (!usablePort) command.addAll(List.of("--port", Integer.toString(port)));
		return command;
	}

	/** De quoi reconnaître ce programme plus tard. Sans cette note, seul {@link #stillRunning} serait faux : le serveur, lui, tourne. */
	private void writeNote(Process started) {
		try {
			Files.createDirectories(work);
			Instant start = started.info().startInstant().orElse(Instant.EPOCH);
			Files.writeString(note(server, work), started.pid() + "\n" + start.toEpochMilli() + "\n");
		} catch (IOException ignored) {
			// Le disque est plein : le serveur le dira mieux que nous.
		}
	}

	private void eraseNote() {
		try {
			Files.deleteIfExists(note(server, work));
		} catch (IOException ignored) {
			// Elle désigne un programme qui n'existe plus : elle ne trompe personne.
		}
	}

	private void listen(Process started) {
		try (var out = started.getInputStream()) {
			log.read(out, news -> {
				switch (news) {
					case DONE -> opened();
					// Quelqu'un a pu l'arrêter en jeu, avec la commande /stop.
					case STOPPING -> advance(Phase.STOPPING);
					case NOTHING -> { }
				}
			});
		} catch (IOException ignored) {
			// Le programme s'est arrêté.
		}
	}

	/** Un fil à part : si le serveur ne lit plus, l'écriture attend, et le jeu ne doit pas attendre avec elle. */
	private void write(Process started) {
		try (OutputStream in = started.getOutputStream()) {
			while (true) {
				in.write((commands.take() + "\n").getBytes(StandardCharsets.UTF_8));
				in.flush();
			}
		} catch (IOException | InterruptedException ignored) {
			// Le programme s'est arrêté.
		}
	}

	private void opened() {
		// Demandé pendant le démarrage : certaines versions refusent une commande reçue trop tôt.
		if (asked) commands.add("stop");
		else background("portcraft-port", this::awaitPort);
	}

	/** Pas de délai maximal : tant que le programme tourne, il peut encore répondre. */
	private void awaitPort() {
		try {
			while (phase == Phase.STARTING && !answers(address, port)) Thread.sleep(PORT_PAUSE);
			advance(Phase.READY);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private ServerException outcome(int code, String world) {
		if (log.done() && code == 0 && !log.crashed()) return null;
		ServerException known = log.problem();
		if (known != null) return known;
		if (!log.done() && locked(world)) return new ServerException(Reason.WORLD_IN_USE, world);
		String words = log.lastWords();
		return new ServerException(Reason.CRASHED, words.isEmpty() ? "code " + code : words);
	}

	/**
	 * Vrai si un autre programme tient ce monde. Sous Windows, le serveur n'en dit qu'un message du système, dans la langue du PC :
	 * après son échec, il faut donc regarder soi-même.
	 */
	private boolean locked(String world) {
		try (FileChannel channel = FileChannel.open(server.directory().resolve(world).resolve("session.lock"), StandardOpenOption.WRITE);
				FileLock lock = channel.tryLock()) {
			return lock == null;
		} catch (OverlappingFileLockException e) {
			// C'est ce jeu : le monde y est ouvert en solo.
			return true;
		} catch (IOException | InvalidPathException e) {
			// Pas de monde, ou pas de verrou.
			return false;
		}
	}

	private synchronized void advance(Phase next) {
		if (next.compareTo(phase) > 0) phase = next;
	}

	// ---- Le port ----

	/** Windows rend le port d'un serveur un peu après sa fin : le relancer aussitôt serait sinon refusé à tort. */
	private boolean awaitFreePort() throws InterruptedException {
		long deadline = System.nanoTime() + PORT_RELEASE.toNanos();
		while (taken(HERE, port) || !address.equals(HERE) && taken(address, port)) {
			if (asked || System.nanoTime() > deadline) return false;
			Thread.sleep(PORT_PAUSE);
		}
		return true;
	}

	/** Vrai si un autre programme s'en sert. Rien n'est mis à l'écoute ici : Windows demanderait une autorisation au joueur. */
	private static boolean taken(InetAddress address, int port) {
		try (Socket trial = new Socket(Proxy.NO_PROXY)) {
			// Ailleurs que sous Windows, les restes d'une partie qui vient de finir passeraient sinon pour un autre programme.
			if (!WINDOWS) trial.setReuseAddress(true);
			trial.bind(new InetSocketAddress(address, port));
		} catch (BindException e) {
			// Si cette adresse n'est pas à ce PC, le port n'y est pour rien.
			return belongsHere(address);
		} catch (IOException e) {
			// Le serveur dira mieux ce qui ne va pas.
		}
		return answers(address, port);
	}

	private static boolean belongsHere(InetAddress address) {
		try {
			return address.isLoopbackAddress() || NetworkInterface.getByInetAddress(address) != null;
		} catch (IOException e) {
			return false;
		}
	}

	private static boolean answers(InetAddress address, int port) {
		try (Socket trial = new Socket(Proxy.NO_PROXY)) {
			trial.connect(new InetSocketAddress(address, port), CONNECT_TIMEOUT);
			return true;
		} catch (IOException e) {
			return false;
		}
	}

	private static int freePort() throws IOException {
		try (Socket trial = new Socket(Proxy.NO_PROXY)) {
			trial.bind(new InetSocketAddress(HERE, 0));
			return trial.getLocalPort();
		}
	}

	// ---- Pour l'interface ----

	public SavedServer server() {
		return server;
	}

	public Phase phase() {
		return phase;
	}

	/** Vrai tant que le programme tourne, quelle que soit la phase, et dès le clic sur « Démarrer ». */
	public boolean alive() {
		Process running = process;
		return phase.compareTo(Phase.STOPPED) < 0 || running != null && running.isAlive();
	}

	/** Préparation du monde, de 0 à 100, ou -1 si le serveur n'en dit rien. */
	public int percent() {
		return log.percent();
	}

	/** Présent seulement en phase {@link Phase#FAILED}. Le détail vient de la console du serveur : à montrer, pas à mettre dans le journal. */
	public ServerException failure() {
		return failure;
	}

	/** Vrai si ce serveur, une fois arrêté, a fini son travail normalement : son monde est donc enregistré. */
	public boolean saved() {
		return saved;
	}

	/** Le port où il écoute sur ce PC. */
	public int port() {
		return port;
	}

	/** L'adresse où il écoute sur ce PC : 127.0.0.1, sauf si « server-ip » en impose une autre. */
	public String address() {
		return address.getHostAddress();
	}

	/** Envoie une commande à la console, sans barre oblique. N'attend jamais. Sans effet si le serveur est arrêté. */
	public void send(String command) {
		// Une seule commande par appel, même si le texte vient d'un copier-coller.
		String line = command.replaceAll("[\\p{Cc}\\u2028\\u2029]+", " ").strip();
		if (!line.isEmpty() && alive()) commands.add(line);
	}

	/** Demande au serveur d'enregistrer le monde puis de s'arrêter. N'attend jamais ; suivre {@link #phase()}. */
	public void stop() {
		asked = true;
		advance(Phase.STOPPING);
		commands.add("stop");
	}

	/** Coupe le programme sans enregistrer. Seulement si {@link #stop()} n'a pas suffi et que le joueur le demande. */
	public void kill() {
		killed = true;
		asked = true;
		advance(Phase.STOPPING);
		Process running = process;
		if (running == null) return;
		// Certains serveurs s'installent dans un second Java. Le retrouver prend un instant : pas sur le fil du jeu.
		background("portcraft-coupure", () -> cut(running.toHandle()));
	}

	/** Les dernières lignes de la console, sans couleurs, de la plus ancienne à la plus récente. */
	public List<String> log() {
		return log.lines();
	}

	/** Change à chaque ligne ajoutée : un écran sait ainsi quand se redessiner. */
	public int logVersion() {
		return log.version();
	}
}
