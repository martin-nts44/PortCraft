package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import portcraft.server.Installer.Choice;
import portcraft.server.Installer.Flavor;
import portcraft.server.ServerException.Reason;

class InstallerTest {
	private static final Path JAVA = Path.of(System.getProperty("java.home"), "bin", "java");
	private static final byte[] SERVER = "le serveur".getBytes(StandardCharsets.UTF_8);
	private static final String ARGS = "libraries/net/neoforged/neoforge/21.1.268/";

	@TempDir
	Path temp;
	private final Map<String, byte[]> pages = new ConcurrentHashMap<>();
	private final ConcurrentLinkedQueue<String> asked = new ConcurrentLinkedQueue<>();
	private final Progress progress = new Progress();
	private Path directory;
	private HttpServer server;
	private String base;
	private Sources sources;

	@BeforeEach
	void start() throws IOException {
		directory = temp.resolve("Mon été");
		server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
		base = "http://127.0.0.1:" + server.getAddress().getPort();
		sources = new Sources(base + "/v3", "127.0.0.1", base, "127.0.0.1", base + "/v2", base, base);
		server.createContext("/", exchange -> {
			asked.add(exchange.getRequestURI().toString());
			byte[] body = pages.get(exchange.getRequestURI().toString());
			byte[] answer = body == null ? "{\"ok\":false}".getBytes(StandardCharsets.UTF_8) : body;
			exchange.sendResponseHeaders(body == null ? 404 : 200, answer.length);
			exchange.getResponseBody().write(answer);
			exchange.close();
		});
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	// ---- Faux sites ----

	private void page(String path, String body) {
		pages.put(path, body.replace("BASE", base).getBytes(StandardCharsets.UTF_8));
	}

	private void paper(String builds) {
		page("/v3/projects/paper/versions/1.21.1/builds", "[" + builds + "]");
	}

	private String build(int id, String channel) throws Exception {
		return build(id, channel, hash("SHA-256", SERVER), "BASE/objects/" + id);
	}

	private String build(int id, String channel, String sha256, String url) {
		pages.put("/objects/" + id, SERVER);
		return """
				{"id":%d,"time":"2025-03-28T16:16:41.212Z","channel":"%s","commits":[],"downloads":{"server:default":{
				"name":"paper-1.21.1-%d.jar","checksums":{"sha256":"%s"},"size":%d,"url":"%s"}}}""".formatted(id, channel, id, sha256, SERVER.length, url);
	}

	private void mojang(int size) throws Exception {
		page("/mc/game/version_manifest_v2.json", """
				{"latest":{"release":"26.4.1","snapshot":"26.4.1"},"versions":[
				{"id":"26.4.1","type":"release","url":"BASE/absent","sha1":"2e78ccd27d8b41f8450ba452a9d47689ee544578"},
				{"id":"1.21.1","type":"release","url":"BASE/v1/packages/1.21.1.json","sha1":"0"}]}""");
		page("/v1/packages/1.21.1.json", """
				{"id":"1.21.1","downloads":{"client":{"url":"BASE/client"},"server":{"sha1":"%s","size":%d,"url":"BASE/v1/objects/server.jar"}},
				"javaVersion":{"component":"java-runtime-delta","majorVersion":21}}""".formatted(hash("SHA-1", SERVER), size));
		pages.put("/v1/objects/server.jar", SERVER);
	}

	private void fabric(String mode) throws Exception {
		mojang(SERVER.length);
		page("/v2/versions/game", "[{\"version\":\"26.4.1\",\"stable\":true},{\"version\":\"1.21.1\",\"stable\":true}]");
		page("/v2/versions/loader", """
				[{"separator":".","build":0,"version":"0.21.0","stable":false},{"separator":".","build":1,"version":"0.20.1","stable":true},
				{"separator":".","build":3,"version":"0.19.3","stable":true}]""");
		page("/v2/versions/installer", "[{\"version\":\"2.0.1\",\"stable\":true},{\"version\":\"1.1.1\",\"stable\":true}]");
		installer("/net/fabricmc/fabric-installer/2.0.1/fabric-installer-2.0.1.jar", mode);
	}

	private void neoForge(String mode) throws Exception {
		page("/api/maven/latest/version/releases/net/neoforged/neoforge?filter=21.1.", "{\"isSnapshot\":false,\"version\":\"21.1.268\"}");
		installer("/releases/net/neoforged/neoforge/21.1.268/neoforge-21.1.268-installer.jar", mode);
	}

	private void installer(String path, String mode) throws Exception {
		byte[] jar = fakeInstaller(mode);
		pages.put(path, jar);
		page(path + ".sha256", hash("SHA-256", jar) + "\n");
	}

	private static String hash(String algorithm, byte[] content) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(content));
	}

	private static byte[] fakeInstaller(String mode) throws IOException {
		Manifest manifest = new Manifest();
		manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
		manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, FakeInstaller.class.getName());
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		String file = FakeInstaller.class.getName().replace('.', '/') + ".class";
		try (JarOutputStream jar = new JarOutputStream(out, manifest); InputStream code = InstallerTest.class.getResourceAsStream("/" + file)) {
			jar.putNextEntry(new JarEntry(file));
			code.transferTo(jar);
			jar.putNextEntry(new JarEntry("mode"));
			jar.write(mode.getBytes(StandardCharsets.UTF_8));
			jar.putNextEntry(new JarEntry("install_profile.json"));
			jar.write("{\"libraries\":[{},{}],\"processors\":[{\"sides\":[\"client\"]},{\"sides\":[\"server\"]},{}]}".getBytes(StandardCharsets.UTF_8));
			jar.putNextEntry(new JarEntry("version.json"));
			jar.write("{\"libraries\":[{}]}".getBytes(StandardCharsets.UTF_8));
		}
		return out.toByteArray();
	}

	/** Ce que font les installateurs de NeoForge et de Fabric, en bien plus court. Sa façon de finir est écrite dans son .jar. */
	public static class FakeInstaller {
		public static void main(String[] args) throws Exception {
			String mode = args[0].equals("child") ? "hang" : new String(FakeInstaller.class.getResourceAsStream("/mode").readAllBytes());
			System.out.println("Running " + String.join(" ", args));
			Path target = Path.of("..");
			switch (mode) {
				case "fail" -> {
					System.out.println("java.lang.OutOfMemoryError: Java heap space\n\tat somewhere");
					System.exit(1);
				}
				case "liar" -> System.out.println("Considering library a:b:1\nFailed to reach Host: maven.neoforged.net [79.127.178.57]");
				case "hang" -> Thread.sleep(60_000);
				case "family" -> {
					Files.writeString(target.resolve("reste"), "x");
					Process child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx32m", "-cp",
							System.getProperty("java.class.path"), FakeInstaller.class.getName(), "child").start();
					Path file = Files.writeString(Path.of("pids"), child.pid() + " " + ProcessHandle.current().pid());
					Files.move(file, target.resolve("pids"));
					Thread.sleep(60_000);
				}
				default -> {
					// Une sortie énorme et une ligne sans fin : le parent doit tout lire sans se remplir.
					for (int i = 0; i < 5_000; i++) System.out.println("Processor: something is going on " + i);
					for (int i = 0; i < 3; i++) System.out.println("Considering library a:b:" + i);
					for (int i = 0; i < 2; i++) System.out.println("  MainClass: a.b.Main");
					System.out.print("x".repeat(200_000));
					Files.writeString(Path.of("neoforge-installer.jar.log"), "journal");
					boolean clean = !System.getenv().containsKey("CLASSPATH") && !System.getenv().containsKey("JAVA_TOOL_OPTIONS");
					if (args[0].equals("server")) {
						Files.writeString(target.resolve("fabric-server-launch.jar"), String.join(" ", args));
					} else if (args[0].equals("--installServer") && clean) {
						Path folder = Files.createDirectories(target.resolve(ARGS));
						Files.writeString(folder.resolve("win_args.txt"), "win");
						Files.writeString(folder.resolve("unix_args.txt"), "unix");
						Files.writeString(target.resolve("user_jvm_args.txt"), "# -Xmx4G");
					}
				}
			}
		}
	}

	private Found install(Flavor flavor) throws ServerException {
		return install(flavor, "1.21.1", Duration.ofSeconds(30));
	}

	private Found install(Flavor flavor, String version, Duration limit) throws ServerException {
		return Installer.install(sources, limit, new Choice(flavor, ServerKind.VANILLA, "", true), version, directory, JAVA, progress);
	}

	/** Chaque échec doit laisser la place nette, sinon un nouvel essai serait refusé. */
	private void fails(Reason reason, Flavor flavor) {
		fails(reason, flavor, "1.21.1", Duration.ofSeconds(30));
	}

	private String fails(Reason reason, Flavor flavor, String version, Duration limit) {
		ServerException e = assertThrows(ServerException.class, () -> install(flavor, version, limit));
		assertEquals(reason, e.reason(), e.getMessage());
		assertFalse(Files.exists(directory), "aucun reste");
		return e.getMessage();
	}

	private String files() throws IOException {
		try (var files = Files.list(directory)) {
			return files.map(file -> file.getFileName().toString()).sorted().collect(Collectors.joining(" "));
		}
	}

	private static String names(List<Choice> choices) {
		return choices.stream().map(choice -> choice.brand() + (choice.stable() ? "" : "?")).collect(Collectors.joining(" "));
	}

	// ---- Choix ----

	@Test
	void putsPluginsFirst() {
		assertEquals("Paper Fabric Vanilla", names(Installer.choices("1.21.1", false)));
		assertEquals("Paper NeoForge Vanilla", names(Installer.choices("1.21.1", true)));
		assertEquals("Paper? Fabric Vanilla", names(Installer.choices("26.4.1", false)));
		assertEquals("Paper? NeoForge? Vanilla", names(Installer.choices("26.4.1", true)));
		assertEquals("Fabric Vanilla", names(Installer.choices("1.21.2", false)));
		assertEquals("Paper? Vanilla?", names(Installer.choices("27.1", false)));
		assertEquals(ServerKind.PLUGINS, Installer.choices("1.21.1", true).getFirst().kind());
	}

	@Test
	void tellsWhoMakesEachServer() {
		for (Flavor flavor : Flavor.values()) {
			assertFalse(flavor.publisher().isEmpty() || flavor.license().isEmpty());
			assertTrue(flavor.page().startsWith("https://"));
		}
	}

	// ---- Paper ----

	@Test
	void takesTheNewestStablePaper() throws Exception {
		paper(build(140, "ALPHA") + "," + build(139, "BETA") + "," + build(132, "STABLE") + "," + build(133, "STABLE"));
		Found found = install(Flavor.PAPER);
		assertEquals(new Found(directory.toAbsolutePath(), Launch.jar("paper.jar"), ServerKind.PLUGINS, "Paper", "1.21.1"), found);
		assertTrue(asked.contains("/objects/133"));
		assertEquals("paper.jar", files());
		assertArrayEquals(SERVER, Files.readAllBytes(directory.resolve("paper.jar")));
	}

	@Test
	void takesATrialPaperWhenNothingIsStable() throws Exception {
		paper(build(90, "NOUVEAU") + "," + build(89, "ALPHA") + "," + build(88, "BETA"));
		install(Flavor.PAPER);
		assertTrue(asked.contains("/objects/88"));
	}

	@Test
	void refusesABadPaper() throws Exception {
		fails(Reason.NOT_AVAILABLE, Flavor.PAPER);
		paper("");
		fails(Reason.NOT_AVAILABLE, Flavor.PAPER);
		paper(build(1, "STABLE", "0".repeat(64), "BASE/objects/1"));
		fails(Reason.CHECKSUM_MISMATCH, Flavor.PAPER);
		paper(build(1, "STABLE", "", "BASE/objects/1"));
		fails(Reason.NETWORK, Flavor.PAPER);
		paper(build(1, "STABLE", hash("SHA-256", SERVER), "https://example.com/paper.jar"));
		fails(Reason.NETWORK, Flavor.PAPER);
		paper("{\"id\":1,\"channel\":\"STABLE\"}");
		fails(Reason.NETWORK, Flavor.PAPER);
	}

	@Test
	void acceptsOnlyOfficialAddresses() throws Exception {
		assertNotNull(Sources.check("https://fill-data.papermc.io/v1/objects/a/paper.jar", "papermc.io"));
		for (String url : List.of("http://fill-data.papermc.io/a", "https://papermc.io.example.com/a", "https://autrepapermc.io/a",
				"https://fill-data.papermc.io@example.com/a", "https://example.com/papermc.io", "file:///papermc.io", "pas une adresse", "")) {
			assertThrows(ServerException.class, () -> Sources.check(url, "papermc.io"), url);
		}
	}

	// ---- Mojang ----

	@Test
	void installsVanilla() throws Exception {
		mojang(SERVER.length);
		Files.createDirectory(directory);
		Found found = install(Flavor.VANILLA);
		assertEquals(Launch.jar("server.jar"), found.launch());
		assertEquals("Vanilla", found.brand());
		assertEquals("server.jar", files(), "le contrat reste à accepter par le joueur");
	}

	@Test
	void refusesABadVanilla() throws Exception {
		mojang(SERVER.length + 1);
		fails(Reason.CHECKSUM_MISMATCH, Flavor.VANILLA);
		fails(Reason.NOT_AVAILABLE, Flavor.VANILLA, "1.99", Duration.ofSeconds(30));
		fails(Reason.NOT_AVAILABLE, Flavor.VANILLA, "../1.21.1", Duration.ofSeconds(30));
	}

	// ---- Fabric ----

	@Test
	void installsFabric() throws Exception {
		fabric("ok");
		Found found = install(Flavor.FABRIC);
		assertEquals(Launch.jar("fabric-server-launch.jar"), found.launch());
		assertEquals(ServerKind.MODS, found.kind());
		assertEquals("fabric-server-launch.jar server.jar", files());
		assertEquals("server -dir .. -mcversion 1.21.1 -loader 0.20.1", Files.readString(directory.resolve("fabric-server-launch.jar")));
		fails(Reason.NOT_AVAILABLE, "1.99");
	}

	private void fails(Reason reason, String version) {
		directory = temp.resolve("autre");
		fails(reason, Flavor.FABRIC, version, Duration.ofSeconds(30));
	}

	// ---- NeoForge ----

	@Test
	void installsNeoForge() throws Exception {
		neoForge("ok");
		Found found = install(Flavor.NEOFORGE);
		String system = System.getProperty("os.name").startsWith("Windows") ? "win" : "unix";
		assertEquals(new Launch(List.of("@user_jvm_args.txt"), List.of("@" + ARGS + system + "_args.txt")), found.launch());
		assertEquals("NeoForge", found.brand());
		assertEquals("libraries user_jvm_args.txt", files(), "ni installateur ni journal");
		assertEquals("NeoForge 21.1.268", progress.detail());
		assertEquals(100, progress.percent());
	}

	@Test
	void explainsAFailedInstaller() throws Exception {
		neoForge("fail");
		fails(Reason.MEMORY, Flavor.NEOFORGE);
		neoForge("liar");
		String message = fails(Reason.INSTALL_FAILED, Flavor.NEOFORGE, "1.21.1", Duration.ofSeconds(30));
		assertTrue(message.contains("maven.neoforged.net") && !message.contains("79.127"), message);
		assertEquals(16, progress.percent(), "une bibliothèque sur trois");
		neoForge("hang");
		fails(Reason.INSTALL_FAILED, Flavor.NEOFORGE, "1.21.1", Duration.ofMillis(300));
		page("/releases/net/neoforged/neoforge/21.1.268/neoforge-21.1.268-installer.jar.sha256", "0".repeat(64));
		fails(Reason.CHECKSUM_MISMATCH, Flavor.NEOFORGE);
		page("/api/maven/latest/version/releases/net/neoforged/neoforge?filter=21.1.", "{\"version\":\"21.10.64\"}");
		fails(Reason.NETWORK, Flavor.NEOFORGE);
	}

	@Test
	void stopsTheInstallerAndItsChildrenWhenCancelled() throws Exception {
		neoForge("family");
		Path pids = directory.resolve("pids");
		List<ProcessHandle> family = new ArrayList<>();
		Thread player = Thread.ofPlatform().start(() -> {
			try {
				while (!Files.exists(pids)) Thread.sleep(20);
				for (String pid : Files.readString(pids).split(" ")) family.add(ProcessHandle.of(Long.parseLong(pid)).orElseThrow());
			} catch (IOException | InterruptedException e) {
				throw new IllegalStateException(e);
			} finally {
				progress.cancel();
			}
		});
		fails(Reason.CANCELLED, Flavor.NEOFORGE);
		player.join();
		assertEquals(2, family.size());
		for (ProcessHandle member : family) assertFalse(member.isAlive());
	}

	@Test
	void findsTheNeoForgeSeries() throws Exception {
		assertEquals("21.0.", Installer.neoForgeSeries("1.21"));
		assertEquals("21.1.", Installer.neoForgeSeries("1.21.1"));
		assertEquals("21.11.", Installer.neoForgeSeries("1.21.11"));
		assertEquals("26.2.0.", Installer.neoForgeSeries("26.2"));
		assertEquals("26.4.1.", Installer.neoForgeSeries("26.4.1"));
		assertThrows(ServerException.class, () -> Installer.neoForgeSeries("26.5-snapshot-1"));
	}

	// ---- Dossier ----

	@Test
	void neverTouchesAFolderInUse() throws Exception {
		mojang(SERVER.length);
		Files.createDirectory(directory);
		Path mine = Files.writeString(directory.resolve("monde.txt"), "à moi");
		assertEquals(Reason.FILES, assertThrows(ServerException.class, () -> install(Flavor.VANILLA)).reason());
		assertEquals("à moi", Files.readString(mine));
		assertTrue(asked.isEmpty(), "rien n'est téléchargé pour rien");
		directory = mine;
		assertEquals(Reason.FILES, assertThrows(ServerException.class, () -> install(Flavor.VANILLA)).reason());
		directory = temp.resolve("a+b");
		fails(Reason.FILES, Flavor.PAPER);
		install(Flavor.VANILLA);
		assertEquals("server.jar", files());
	}

	@Test
	void keepsTheEmptyFolderOfThePlayer() throws Exception {
		Files.createDirectory(directory);
		progress.cancel();
		assertEquals(Reason.CANCELLED, assertThrows(ServerException.class, () -> install(Flavor.VANILLA)).reason());
		assertEquals("", files());
	}
}
