package portcraft.server;

import static org.junit.jupiter.api.Assertions.*;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URISyntaxException;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.function.BooleanSupplier;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import portcraft.core.HostGate;
import portcraft.server.RunningServer.Phase;
import portcraft.server.ServerException.Reason;

/** De vrais programmes, mais jamais un vrai serveur : {@link RunningServerFake} imite ses lignes, ses commandes et son port. */
class RunningServerTest {
	private static final long LIMIT = 10_000;

	/** Des espaces et des accents, comme dans les dossiers des joueurs. */
	@TempDir
	Path folder;
	private Path directory;
	private Path work;
	private RunningServer running;

	@BeforeEach
	void prepare() throws IOException {
		directory = Files.createDirectories(folder.resolve("Serveur de Zoé"));
		work = folder.resolve("Données de Portcraft");
		// Ce faux serveur n'a pas de contrat ; c'est la lecture du fichier qui est essayée.
		Files.writeString(directory.resolve("eula.txt"), "eula=true\n");
		// Comme un vrai dossier NeoForge : ces options ne doivent pas l'emporter sur le réglage du joueur.
		Files.writeString(directory.resolve("user_jvm_args.txt"), "# options\n-Xms800m\n-Xmx900m\n-XX:+UseSerialGC\n-XX:TieredStopAtLevel=1\n");
		writeJar(directory.resolve(RunningServerFake.JAR));
		port(freePort());
	}

	@AfterEach
	void cleanUp() {
		if (running != null && running.alive()) {
			running.kill();
			await("la fin du faux serveur", () -> !running.alive());
		}
		await("les fichiers rendus", this::erased);
	}

	/** Windows rend les fichiers d'un programme un peu après sa fin, et JUnit n'attend pas pour effacer son dossier. */
	private boolean erased() {
		try (Stream<Path> files = Files.walk(folder)) {
			for (Path file : files.sorted(Comparator.reverseOrder()).toList()) if (!file.equals(folder)) Files.delete(file);
			return true;
		} catch (IOException | UncheckedIOException e) {
			return false;
		}
	}

	private SavedServer named(String jar) throws IOException {
		Files.move(directory.resolve(RunningServerFake.JAR), directory.resolve(jar));
		return new SavedServer("faux", "Serveur de Zoé", directory, new Launch(List.of("@user_jvm_args.txt"), List.of("-jar", jar)), ServerKind.PLUGINS,
				"Faux", "1.21.1", 64, false);
	}

	private static void writeJar(Path file) throws IOException {
		Manifest manifest = new Manifest();
		manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
		manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, RunningServerFake.class.getName());
		String name = RunningServerFake.class.getName().replace('.', '/') + ".class";
		try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(file), manifest);
				InputStream code = RunningServerFake.class.getClassLoader().getResourceAsStream(name)) {
			jar.putNextEntry(new ZipEntry(name));
			code.transferTo(jar);
		}
	}

	private static int freePort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0, 1, HostGate.THIS_PC)) {
			return socket.getLocalPort();
		}
	}

	/** N'écoute que sur ce PC : sinon, Windows demanderait une autorisation. */
	private void port(int port) throws IOException {
		Files.writeString(directory.resolve("server.properties"), "server-ip=127.0.0.1\nserver-port=" + port + "\nlevel-name=monde\n");
	}

	private void start(String... habits) {
		running = RunningServer.start(RunningServerFakeGame.saved(directory, 64, habits), RunningServer.java(), work);
	}

	private static void await(String what, BooleanSupplier condition) {
		long deadline = System.nanoTime() + LIMIT * 1_000_000;
		while (!condition.getAsBoolean()) {
			if (System.nanoTime() > deadline) fail("jamais arrivé : " + what);
			try {
				Thread.sleep(5);
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		}
	}

	private void awaitPhase(Phase wanted) {
		await(wanted + " (" + running.phase() + ")", () -> running.phase().compareTo(wanted) >= 0);
		assertEquals(wanted, running.phase(), () -> running.failure() + "\n" + String.join("\n", running.log()));
	}

	private void awaitLine(String line) {
		await(line, () -> running.log().contains(line));
	}

	private void assertFailure(Reason reason) {
		awaitPhase(Phase.FAILED);
		assertEquals(reason, running.failure().reason(), running.failure()::getMessage);
		assertFalse(running.alive());
	}

	private Properties facts() throws IOException {
		Properties facts = new Properties();
		try (var in = Files.newBufferedReader(directory.resolve(RunningServerFake.FACTS))) {
			facts.load(in);
		}
		return facts;
	}

	private boolean saved() {
		return Files.exists(directory.resolve(RunningServerFake.SAVED));
	}

	@Test
	void startsListensAndStops() throws IOException {
		String before = Files.readString(directory.resolve("server.properties"));
		start();
		assertTrue(running.alive(), "dès le clic");
		awaitPhase(Phase.READY);
		assertNull(running.failure());
		assertEquals(before, "server-ip=127.0.0.1\nserver-port=" + running.port() + "\nlevel-name=monde\n");
		assertEquals("127.0.0.1", running.address());
		assertEquals(42, running.percent());
		assertTrue(running.log().contains("[12:34:56 INFO]: Done (1.234s)! For help, type \"help\""), "sans couleurs");
		assertTrue(RunningServer.stillRunning(running.server(), work));

		assertTrue(Integer.parseInt(facts().getProperty("memoire")) <= 64, "le réglage du joueur l'emporte");
		assertEquals("[nogui]", facts().getProperty("options"));
		assertEquals(directory.toRealPath(), Path.of(facts().getProperty("dossier")).toRealPath());
		assertEquals("portcraft.agent.StopAtEnd", facts().getProperty("entree"));

		int version = running.logVersion();
		running.send("say Bonjour Zoé\nstop");
		awaitLine("[12:34:56] [Server thread/INFO]: [Server] Bonjour Zoé stop");
		assertTrue(running.logVersion() > version);
		assertEquals(Phase.READY, running.phase());

		RunningServer second = RunningServer.start(running.server(), RunningServer.java(), work);
		await("le refus du second", () -> second.phase() == Phase.FAILED);
		assertEquals(Reason.WORLD_IN_USE, second.failure().reason());

		running.stop();
		assertNotEquals(Phase.READY, running.phase(), "visible aussitôt");
		awaitPhase(Phase.STOPPED);
		assertTrue(saved());
		assertTrue(running.saved());
		assertFalse(running.alive());
		assertFalse(RunningServer.stillRunning(running.server(), work));
		assertEquals(before, Files.readString(directory.resolve("server.properties")));
		running.send("say Trop tard");
	}

	@Test
	void aStopTypedInGameIsNotACrash() {
		start();
		awaitPhase(Phase.READY);
		running.send("stop");
		awaitPhase(Phase.STOPPED);
		assertNull(running.failure());
	}

	@Test
	void stopsWhileStarting() {
		start("lent");
		awaitLine("[12:34:56] [ServerMain/INFO]: Starting minecraft server version 1.21.1");
		running.stop();
		assertEquals(Phase.STOPPING, running.phase());
		awaitPhase(Phase.STOPPED);
		assertTrue(saved());
	}

	@Test
	void stopsBeforeEvenStarting() {
		start();
		running.stop();
		awaitPhase(Phase.STOPPED);
		assertNull(running.failure());
		assertFalse(running.saved(), "rien n'a tourné");
	}

	@Test
	void killsAServerThatDoesNotListen() throws IOException {
		start("sourd", "parent");
		awaitPhase(Phase.READY);
		long child = child();
		running.stop();
		running.kill();
		awaitPhase(Phase.STOPPED);
		assertFalse(saved());
		assertFalse(running.saved());
		await("la fin de l'enfant", () -> !alive(child));
	}

	/** Le programme que le faux serveur a lancé, comme le fait un hybride pour s'installer. */
	private long child() throws IOException {
		long child = Long.parseLong(facts().getProperty("enfant"));
		assertTrue(alive(child));
		return child;
	}

	private static boolean alive(long program) {
		return ProcessHandle.of(program).filter(ProcessHandle::isAlive).isPresent();
	}

	/** « = » coupe l'option de Java, et un Windows français ne sait pas lui transmettre les autres. */
	@Test
	void startsWhateverTheFolderOfTheGame() {
		work = folder.resolve("jeu=v1 冒険 Łukasz");
		start();
		awaitPhase(Phase.READY);
		assertTrue(Files.exists(directory.resolve("portcraft-arret.jar")));
		running.stop();
		awaitPhase(Phase.STOPPED);
		assertTrue(saved());
	}

	@Test
	void startsWhateverTheFolderOfTheServer() throws IOException {
		Path odd = folder.resolve("冒険 = Łukasz");
		Files.move(directory, odd);
		directory = odd;
		start();
		awaitPhase(Phase.READY);
		assertEquals("portcraft.agent.StopAtEnd", facts().getProperty("entree"));
	}

	@Test
	void startsOddlyNamedFiles() throws IOException {
		for (String name : List.of("@a.jar", "-x.jar", "mon serveur été & %PATH%.jar")) {
			running = RunningServer.start(named(name), RunningServer.java(), work);
			awaitPhase(Phase.READY);
			running.stop();
			awaitPhase(Phase.STOPPED);
			Files.move(directory.resolve(name), directory.resolve(RunningServerFake.JAR));
		}
	}

	@Test
	void refusesANameThatJavaCannotRead() throws IOException {
		String odd = "a" + File.pathSeparator + "b.jar";
		// « : » n'existe pas dans un nom sous Windows, mais « ; » si.
		SavedServer server = named(odd);
		assertEquals(odd, RunningServer.unreadable(server));
		running = RunningServer.start(server, RunningServer.java(), work);
		assertFailure(Reason.FILES);
		assertTrue(running.failure().getMessage().contains(odd));
		assertTrue(running.log().isEmpty());

		Launch foreign = Launch.jar("サーバー.jar");
		SavedServer japanese = new SavedServer("j", "J", directory, foreign, ServerKind.VANILLA, "Vanilla", null, 64, false);
		boolean known = Charset.forName(System.getProperty("sun.jnu.encoding")).newEncoder().canEncode("サーバー");
		assertEquals(known ? null : "サーバー.jar", RunningServer.unreadable(japanese));
		assertNull(RunningServer.unreadable(RunningServerFakeGame.saved(directory, 64)));
	}

	@Test
	void refusesAPortInUse() throws IOException {
		try (ServerSocket other = new ServerSocket(0, 1, HostGate.THIS_PC)) {
			port(other.getLocalPort());
			start();
			assertFailure(Reason.PORT_IN_USE);
			assertTrue(running.log().isEmpty(), "rien n'a été lancé");
		}
	}

	@Test
	void findsAPortWhenNoneIsGiven() throws IOException {
		port(0);
		start();
		awaitPhase(Phase.READY);
		assertTrue(running.port() > 0);
		assertEquals("[nogui, --port, " + running.port() + "]", facts().getProperty("options"));
	}

	@Test
	void refusesWithoutTheContract() throws IOException {
		Files.writeString(directory.resolve("eula.txt"), "eula=false\n");
		start();
		assertFailure(Reason.EULA);
		assertTrue(running.log().isEmpty());
	}

	@Test
	void refusesAFolderThatPaperRefuses() throws IOException {
		directory = Files.createDirectories(folder.resolve("Paper + plugins"));
		SavedServer paper = new SavedServer("p", "Paper", directory, Launch.jar("paper.jar"), ServerKind.PLUGINS, "Paper", "1.21.1", 64, false);
		running = RunningServer.start(paper, RunningServer.java(), work);
		assertFailure(Reason.FILES);
		assertTrue(running.failure().getMessage().contains("+"));
	}

	@Test
	void explainsACrash() {
		start();
		awaitPhase(Phase.READY);
		// Un joueur bavard ne doit pas changer la raison.
		running.send("chat java.lang.OutOfMemoryError: Java heap space");
		running.send("chat Stopping server");
		running.send("plante");
		assertFailure(Reason.CRASHED);
		assertTrue(running.failure().getMessage().contains("java.lang.IllegalStateException: raté"), running.failure()::getMessage);
		assertFalse(running.failure().getMessage().contains("Bob"));
	}

	/** Un vrai message de Java : aucune mémoire n'est prise, il refuse aussitôt. */
	@Test
	void explainsALackOfMemory() {
		running = RunningServer.start(RunningServerFakeGame.saved(directory, 200_000_000), RunningServer.java(), work);
		assertFailure(Reason.MEMORY);
	}

	@Test
	void explainsAWorldOpenElsewhere() throws IOException {
		Files.createDirectories(directory.resolve("monde"));
		try (var channel = FileChannel.open(directory.resolve("monde/session.lock"), StandardOpenOption.CREATE,
				StandardOpenOption.WRITE); var lock = channel.lock()) {
			assertTrue(lock.isValid());
			start("verrou");
			assertFailure(Reason.WORLD_IN_USE);
		}
	}

	/** Le vrai cas : un autre programme joue le rôle du jeu, lance le serveur, puis disparaît d'un coup. */
	@Test
	void savesTheWorldWhenTheGameDies() throws IOException, InterruptedException, URISyntaxException {
		playThenCrash("lent-a-enregistrer");
		SavedServer server = RunningServerFakeGame.saved(directory, 64);
		assertTrue(RunningServer.stillRunning(server, work), "il finit d'enregistrer");
		running = RunningServer.start(server, RunningServer.java(), work);
		assertFailure(Reason.WORLD_IN_USE);
		await("l'arrêt du serveur orphelin", () -> !RunningServer.stillRunning(server, work));
		assertTrue(saved());
		assertEquals("", facts().getProperty("intrus"));
	}

	private void playThenCrash(String... habits) throws IOException, InterruptedException, URISyntaxException {
		String classes = Path.of(RunningServer.class.getProtectionDomain().getCodeSource().getLocation().toURI()) + File.pathSeparator
				+ Path.of(RunningServerFakeGame.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		List<String> command = new ArrayList<>(List.of(RunningServer.java().toString(), "-Xmx64m", "-XX:+UseSerialGC", "-Dstdout.encoding=UTF-8",
				"-cp", classes, RunningServerFakeGame.class.getName(), directory.toString(), work.toString()));
		command.addAll(List.of(habits));
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.environment().put("JAVA_TOOL_OPTIONS", "-Dintrus=oui");
		builder.environment().put("WT_SESSION", "oui");
		Process game = builder.redirectError(ProcessBuilder.Redirect.DISCARD).start();
		String said = new String(game.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
		assertEquals(1, game.waitFor(), said);
		assertEquals("READY", said);
	}

	/** Un serveur bloqué survit au jeu et n'écoute plus : il faut pouvoir l'arrêter depuis le jeu suivant. */
	@Test
	void cutsAStuckServerLeftByAnotherGame() throws IOException, InterruptedException, URISyntaxException {
		SavedServer server = RunningServerFakeGame.saved(directory, 64);
		RunningServer.killLeftover(server, work);
		playThenCrash("sourd", "parent");
		long child = child();
		assertTrue(RunningServer.stillRunning(server, work));
		Path note = work.resolve("server-faux.pid");
		List<String> right = Files.readAllLines(note);
		// Le même numéro, mais un programme parti à une autre heure : ce n'est pas le nôtre.
		Files.write(note, List.of(right.get(0), Long.toString(Long.parseLong(right.get(1)) - 60_000)));
		RunningServer.killLeftover(server, work);
		assertTrue(alive(Long.parseLong(right.get(0))));

		Files.write(note, right);
		RunningServer.killLeftover(server, work);
		assertFalse(alive(Long.parseLong(right.get(0))));
		assertFalse(alive(child));
		assertFalse(RunningServer.stillRunning(server, work));
		start();
		awaitPhase(Phase.READY);
	}
}

/** Imite un vrai serveur. Lancé dans son propre Java, depuis un .jar qui ne contient que cette classe. */
final class RunningServerFake {
	static final String JAR = "faux-serveur.jar";
	static final String FACTS = "faits.properties";
	static final String SAVED = "monde-enregistre";
	private static final String GAME = "[12:34:56] [Server thread/INFO]: ";

	public static void main(String[] arguments) throws Exception {
		stopOneDay();
		if (List.of(arguments).contains("enfant")) Thread.sleep(Long.MAX_VALUE);
		List<String> options = new ArrayList<>(List.of(arguments));
		Process child = options.remove("parent") ? new ProcessBuilder(ProcessHandle.current().info().command().orElseThrow(), "-Xmx32m",
				"-XX:+UseSerialGC", "-cp", JAR, RunningServerFake.class.getName(), "enfant").start() : null;
		boolean slow = options.remove("lent");
		boolean slowSave = options.remove("lent-a-enregistrer");
		boolean deaf = options.remove("sourd");
		writeFacts(options, child);
		System.out.println("[12:34:56] [ServerMain/INFO]: Starting minecraft server version 1.21.1");
		if (options.remove("verrou")) {
			// Ce que dit Windows, dans la langue du PC.
			System.out.println("[12:34:56] [ServerMain/ERROR]: Failed to start the minecraft server\njava.io.IOException: Le processus ne peut pas accéder au fichier");
			System.exit(0);
		}
		Properties settings = new Properties();
		try (InputStream in = Files.newInputStream(Path.of("server.properties"))) {
			settings.load(in);
		}
		int named = options.indexOf("--port");
		int port = Integer.parseInt(named < 0 ? settings.getProperty("server-port") : options.get(named + 1));
		System.out.println(GAME + "Preparing spawn area: 0%");
		if (slow) Thread.sleep(400);
		ServerSocket socket = new ServerSocket(port, 50, InetAddress.getLoopbackAddress());
		System.out.println(GAME + "Preparing spawn area: 42%");
		System.out.println("[12:34:56 INFO]: Done preparing level \"monde\" (1.000s)");
		System.out.println("\u001B[32m[12:34:56 INFO]: Done (1.234s)! For help, type \"help\"\u001B[m");
		BufferedReader commands = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
		String line;
		while ((line = commands.readLine()) != null) {
			if (line.startsWith("say ")) System.out.println(GAME + "[Server] " + line.substring(4));
			if (line.startsWith("chat ")) System.out.println(GAME + "<Bob> " + line.substring(5));
			if (line.equals("plante")) {
				System.out.println("[12:34:56] [Server thread/ERROR]: Encountered an unexpected exception");
				System.out.println("java.lang.IllegalStateException: raté\n\tat net.minecraft.Machin.truc(Machin.java:1)");
				System.out.println(GAME + "Stopping server");
				// Un vrai serveur qui plante finit souvent avec le code 0.
				System.exit(0);
			}
			if (line.equals("stop") && !deaf) {
				System.out.println(GAME + "Stopping the server\n" + GAME + "Stopping server");
				socket.close();
				if (slowSave) Thread.sleep(1_500);
				Files.writeString(Path.of(SAVED), "ok");
				System.exit(0);
			}
		}
		// Comme un vrai serveur : la fin de l'entrée ne l'arrête pas.
		Thread.sleep(Long.MAX_VALUE);
	}

	/** Un essai interrompu ne doit rien laisser derrière lui. */
	private static void stopOneDay() {
		Thread.ofPlatform().daemon().start(() -> {
			try {
				Thread.sleep(20_000);
			} catch (InterruptedException ignored) { }
			Runtime.getRuntime().halt(99);
		});
	}

	private static void writeFacts(List<String> options, Process child) throws IOException {
		Properties facts = new Properties();
		if (child != null) facts.setProperty("enfant", Long.toString(child.pid()));
		facts.setProperty("memoire", Long.toString(Runtime.getRuntime().maxMemory() / (1024 * 1024)));
		facts.setProperty("options", options.toString());
		facts.setProperty("dossier", Path.of("").toAbsolutePath().toString());
		facts.setProperty("entree", System.in.getClass().getName());
		facts.setProperty("intrus", System.getProperty("intrus", "") + (System.getenv("WT_SESSION") == null ? "" : "WT_SESSION"));
		try (var out = Files.newBufferedWriter(Path.of(FACTS))) {
			facts.store(out, null);
		}
	}
}

/** Tient la place du jeu, puis disparaît comme lors d'un plantage. */
final class RunningServerFakeGame {
	public static void main(String[] arguments) throws InterruptedException {
		String[] habits = Arrays.copyOfRange(arguments, 2, arguments.length);
		RunningServer running = RunningServer.start(saved(Path.of(arguments[0]), 64, habits), RunningServer.java(), Path.of(arguments[1]));
		while (running.phase() == Phase.STARTING) Thread.sleep(10);
		System.out.println(running.phase() == Phase.READY ? "READY" : running.failure() + "\n" + running.log());
		Runtime.getRuntime().halt(1);
	}

	static SavedServer saved(Path directory, int memoryMb, String... habits) {
		List<String> program = new ArrayList<>(List.of("-jar", RunningServerFake.JAR));
		program.addAll(List.of(habits));
		return new SavedServer("faux", "Serveur de Zoé", directory, new Launch(List.of("@user_jvm_args.txt"), program), ServerKind.MODS, "Faux",
				"1.21.1", memoryMb, false);
	}
}
