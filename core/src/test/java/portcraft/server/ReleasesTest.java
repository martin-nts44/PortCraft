package portcraft.server;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import portcraft.server.Releases.Release;
import portcraft.server.ServerException.Reason;

@ResourceLock("github")
class ReleasesTest {
	private static final byte[] JAR = "le nouveau mod".getBytes(StandardCharsets.UTF_8);
	private final String api = Releases.api;
	private final String site = Releases.site;
	@TempDir
	Path folder;
	private HttpServer server;
	private String page;
	private int asked;

	@BeforeEach
	void open() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			boolean list = exchange.getRequestURI().getPath().equals("/repos/martin-nts44/PortCraft/releases/latest");
			byte[] body = list ? page.getBytes(StandardCharsets.UTF_8) : JAR;
			if (!list) asked++;
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		Releases.api = "http://127.0.0.1:" + server.getAddress().getPort();
		Releases.site = Releases.api + "/";
	}

	@AfterEach
	void close() {
		server.stop(0);
		Releases.api = api;
		Releases.site = site;
	}

	private static String sha256(byte[] content) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
	}

	private String asset(String name, String digest) {
		return "{\"name\":\"%s\",\"size\":%d,\"digest\":%s,\"browser_download_url\":\"%s/%s\"}".formatted(name, JAR.length, digest, Releases.api, name);
	}

	private void publish(String tag, String digest) {
		page = "{\"tag_name\":\"" + tag + "\",\"assets\":[" + asset("portcraft-forge-1.21.1-1.10.0.jar", digest) + "," + asset("portcraft-1.10.0.jar", digest) + "]}";
	}

	@Test
	void findsTheJarOfThisGame() throws Exception {
		String digest = "\"sha256:" + sha256(JAR) + "\"";
		publish("v1.10.0", digest);
		Release found = Releases.newer("1.9.2", "neoforge", "1.21.1");
		assertEquals("1.10.0", found.version());
		assertEquals("portcraft-1.10.0.jar", found.file());
		assertEquals("portcraft-forge-1.21.1-1.10.0.jar", Releases.newer("1.9.2", "forge", "1.21.1").file());
		assertNull(Releases.newer("1.9.2", "forge", "1.21.4"), "aucun jar pour ce jeu");
		assertNull(Releases.newer("1.10.0", "fabric", "1.21.1"), "déjà là");
		assertNull(Releases.newer("2.0", "fabric", "1.21.1"), "plus récent que ce qui est publié");
		assertNull(Releases.newer("dev", "fabric", "1.21.1"));
		publish("v1.10.0-beta", digest);
		assertNull(Releases.newer("1.9.2", "fabric", "1.21.1"), "une version d'essai");
		publish("v1.10.0", "null");
		assertNull(Releases.newer("1.9.2", "fabric", "1.21.1"), "sans empreinte");
		publish("v1.10.0", digest);
		Releases.site = "https://github.com/";
		assertNull(Releases.newer("1.9.2", "fabric", "1.21.1"), "ailleurs que sur GitHub");
	}

	@Test
	void keepsOnlyAJarItCanTrust() throws Exception {
		Path waiting = folder.resolve("attente");
		Files.createDirectories(waiting);
		Files.writeString(waiting.resolve("portcraft-1.9.9.jar"), "jamais installé");
		publish("v1.10.0", "\"sha256:" + sha256(JAR) + "\"");
		Release good = Releases.newer("1.9.2", "fabric", "1.21.1");
		Path jar = Releases.download(good, waiting);
		assertArrayEquals(JAR, Files.readAllBytes(jar));
		assertFalse(Files.exists(waiting.resolve("portcraft-1.9.9.jar")));
		assertEquals(jar, Releases.download(good, waiting));
		assertEquals(1, asked, "inutile de le reprendre");

		Release wrong = new Release("1.10.0", "portcraft-1.10.0.jar", good.url(), good.size(), "0".repeat(64));
		assertEquals(Reason.CHECKSUM_MISMATCH, assertThrows(ServerException.class, () -> Releases.download(wrong, waiting)).reason());
		try (var left = Files.list(waiting)) {
			assertEquals(0, left.count(), "rien ne reste d'un fichier refusé");
		}
	}
}
