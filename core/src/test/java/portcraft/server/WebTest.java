package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import portcraft.server.ServerException.Reason;

class WebTest {
	private static final byte[] CONTENT = "un fichier".getBytes(java.nio.charset.StandardCharsets.UTF_8);
	private static final String SHA256 = "4dd5d2dd4b1a1a9d3d1f0a1ad2f2b0c1";

	@TempDir
	Path directory;
	private HttpServer server;
	private String base;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
		base = "http://127.0.0.1:" + server.getAddress().getPort();
		answer("/file", 200, CONTENT, null);
		answer("/json", 200, "{\"a\":1}".getBytes(), null);
		answer("/broken", 200, "{\"a\":".getBytes(), null);
		answer("/moved", 302, new byte[0], "/file");
		answer("/unsafe", 302, new byte[0], "http://example.com/file");
		answer("/loop", 302, new byte[0], "/loop");
		answer("/error", 500, new byte[0], null);
		answer("/garbled", 302, new byte[0], "ht tp://[");
		server.createContext("/echo", exchange -> {
			byte[] body = exchange.getRequestBody().readAllBytes();
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private void answer(String path, int status, byte[] body, String location) {
		server.createContext(path, exchange -> {
			if (!exchange.getRequestURI().getPath().equals(path)) status(exchange, 404, new byte[0]);
			else {
				if (location != null) exchange.getResponseHeaders().add("Location", location);
				status(exchange, status, body);
			}
		});
	}

	private static void status(com.sun.net.httpserver.HttpExchange exchange, int status, byte[] body) throws IOException {
		exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
		if (body.length > 0) exchange.getResponseBody().write(body);
		exchange.close();
	}

	private Reason failure(String path) {
		return assertThrows(ServerException.class, () -> Web.file(base + path, directory.resolve("f"), null, new Progress())).reason();
	}

	@Test
	void downloadsAndFollowsRedirects() throws Exception {
		Path target = directory.resolve("nouveau/f");
		Web.file(base + "/moved", target, null, new Progress());
		assertArrayEquals(CONTENT, Files.readAllBytes(target));
		Web.file(base + "/file", target, new Web.Hash("SHA-256", Web.hash(target, "SHA-256")), new Progress());
		assertArrayEquals(CONTENT, Files.readAllBytes(target));
	}

	@Test
	void keepsTheOldFileWhenTheHashIsWrong() throws Exception {
		Path target = Files.writeString(directory.resolve("f"), "ancien");
		ServerException e = assertThrows(ServerException.class,
				() -> Web.file(base + "/file", target, new Web.Hash("SHA-256", SHA256), new Progress()));
		assertEquals(Reason.CHECKSUM_MISMATCH, e.reason());
		assertEquals("ancien", Files.readString(target));
		try (var files = Files.list(directory)) {
			assertEquals(1, files.count(), "aucun reste de téléchargement");
		}
	}

	@Test
	void explainsFailures() {
		assertEquals(Reason.NOT_AVAILABLE, failure("/absent"));
		assertEquals(Reason.NETWORK, failure("/error"));
		assertEquals(Reason.NETWORK, failure("/loop"));
		assertEquals(Reason.NETWORK, failure("/garbled"));
		assertEquals(Reason.NETWORK, failure("/unsafe"));
		assertFalse(Files.exists(directory.resolve("f")));
	}

	@Test
	void stopsWhenCancelled() {
		Progress progress = new Progress();
		progress.cancel();
		ServerException e = assertThrows(ServerException.class, () -> Web.file(base + "/file", directory.resolve("f"), null, progress));
		assertEquals(Reason.CANCELLED, e.reason());
	}

	@Test
	void readsJson() throws Exception {
		assertEquals(1, Web.json(base + "/json").getAsJsonObject().get("a").getAsInt());
		assertEquals("[2]", Web.json(base + "/echo", JsonParser.parseString("[2]")).toString());
		assertEquals(Reason.NETWORK, assertThrows(ServerException.class, () -> Web.json(base + "/broken")).reason());
	}
}
