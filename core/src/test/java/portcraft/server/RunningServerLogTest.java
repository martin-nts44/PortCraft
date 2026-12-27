package portcraft.server;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import portcraft.server.ServerException.Reason;
import portcraft.server.ServerLog.News;

/** Les lignes viennent des vrais serveurs, relevées dans leur code. */
class RunningServerLogTest {
	private static final String VANILLA = "[12:34:56] [Server thread/INFO]: ";
	private static final String READY = "Done (12.345s)! For help, type \"help\"";
	private final ServerLog log = new ServerLog();

	private Reason reason() {
		return log.problem() == null ? null : log.problem().reason();
	}

	@Test
	void recognisesEveryKindOfConsole() {
		for (String prefix : List.of(VANILLA, "[12:34:56 INFO]: ", "[12:34:56] [Server thread/INFO] [minecraft/DedicatedServer]: ",
				"[24Dec2026 12:34:56.789] [Server thread/INFO] [net.minecraft.server.dedicated.DedicatedServer/]: ",
				"[12:34:56] [Server thread/INFO] (Minecraft) ", "\u001B[32m[12:34:56 INFO]: \u001B[38;2;1;2;3m")) {
			ServerLog fresh = new ServerLog();
			assertEquals(News.NOTHING, fresh.add(prefix + "Preparing spawn area: 42%"));
			assertEquals(42, fresh.percent(), prefix);
			assertEquals(News.NOTHING, fresh.add(prefix + "Done preparing level \"world\" (3.210s)"), prefix);
			assertEquals(News.DONE, fresh.add(prefix + READY), prefix);
			assertEquals(News.STOPPING, fresh.add(prefix + "Stopping server"), prefix);
		}
	}

	@Test
	void ignoresWhatPlayersSay() {
		for (String said : List.of("<Bob> ", "[Not Secure] <Bob> ", "[Bob] ", "* Bob ", "Bob issued server command: /me ")) {
			for (String text : List.of(READY, "Preparing spawn area: 99%", "java.lang.OutOfMemoryError: Java heap space",
					"**** FAILED TO BIND TO PORT!", "You need to agree to the EULA in order to run the server.", "Stopping server",
					"Encountered an unexpected exception", "Caused by: java.lang.OutOfMemoryError")) {
				assertEquals(News.NOTHING, log.add(VANILLA + said + text));
				assertEquals(News.NOTHING, log.add("[12:34:56 INFO]: " + said + text));
			}
		}
		assertFalse(log.done());
		assertFalse(log.crashed());
		assertEquals(-1, log.percent());
		assertNull(log.problem());
	}

	@Test
	void explainsFailures() {
		assertReason(Reason.EULA, "[12:34:56] [ServerMain/INFO]: You need to agree to the EULA in order to run the server. Go to eula.txt for more info.");
		assertReason(Reason.PORT_IN_USE, VANILLA + "Starting minecraft server version 26.4.1", "[12:34:56] [Server thread/WARN]: **** FAILED TO BIND TO PORT!",
				"[12:34:56] [Server thread/WARN]: The exception was: java.net.BindException: Address already in use: bind",
				"java.lang.IllegalStateException: Failed to bind to port");
		assertReason(Reason.PORT_IN_USE, "Caused by: io.netty.channel.unix.Errors$NativeIoException: bind(..) failed: Address already in use");
		assertReason(Reason.CRASHED, "[12:34:56] [Server thread/WARN]: **** FAILED TO BIND TO PORT!",
				"[12:34:56] [Server thread/WARN]: The exception was: java.net.BindException: Cannot assign requested address: bind");
		assertReason(Reason.PORT_IN_USE, "Exception in thread \"main\" java.net.BindException: Address already in use: bind");
		assertReason(Reason.MEMORY, "Error occurred during initialization of VM", "Could not reserve enough space for 8388608KB object heap");
		assertReason(Reason.MEMORY, "#", "# There is insufficient memory for the Java Runtime Environment to continue.");
		assertReason(Reason.MEMORY, "[12:34:56] [Server thread/ERROR]: Encountered an unexpected exception", "java.lang.OutOfMemoryError: Java heap space");
		assertReason(Reason.MEMORY, "[12:34:56 WARN]: Exception in thread \"Server thread\" java.lang.OutOfMemoryError: GC overhead limit exceeded");
		assertReason(Reason.JAVA_TOO_OLD, "Error: LinkageError occurred while loading main class net.minecraft.bundler.Main",
				"\tjava.lang.UnsupportedClassVersionError: net/minecraft/bundler/Main has been compiled by a more recent version of the Java Runtime");
		assertReason(Reason.JAVA_TOO_OLD, "Minecraft 26.1 and newer requires running the server with Java 25 or above. Download Java 25");
		assertReason(Reason.WORLD_IN_USE, "[12:34:56] [ServerMain/ERROR]: Failed to start the minecraft server",
				"net.minecraft.util.DirectoryLock$LockException: /srv/world/session.lock: already locked (possibly by other Minecraft instance?)");
		assertReason(Reason.WORLD_TOO_NEW, "[12:34:56] [ServerMain/INFO]: This world was created by an incompatible version.");
		assertReason(Reason.WORLD_TOO_NEW, "[12:34:56 WARN]: java.lang.RuntimeException: Server attempted to load chunk saved with newer version of minecraft! 5141 > 5023");
	}

	private static void assertReason(Reason reason, String... lines) {
		ServerLog fresh = new ServerLog();
		for (String line : lines) fresh.add(line);
		assertNotNull(fresh.problem(), lines[0]);
		assertEquals(reason, fresh.problem().reason(), lines[0]);
	}

	/** Un plugin trop récent se plaint de Java sans que le serveur y soit pour rien. */
	@Test
	void forgetsWhatDidNotPreventTheStart() {
		log.add(VANILLA + "Starting minecraft server version 1.21.1");
		log.add("Caused by: java.lang.UnsupportedClassVersionError: un/Plugin has been compiled by a more recent version");
		assertNull(reason());
		log.add("Caused by: java.net.BindException: Address already in use: bind");
		assertEquals(Reason.PORT_IN_USE, reason());
		assertEquals(News.DONE, log.add(VANILLA + READY));
		assertNull(reason());
	}

	@Test
	void keepsTheUsefulLines() {
		log.add("[12:34:56] [Server thread/ERROR]: Encountered an unexpected exception");
		log.add("java.lang.IllegalStateException: raté");
		log.add("\tat net.minecraft.Machin.truc(Machin.java:1)");
		log.add("\t... 12 more");
		log.add(VANILLA + "Stopping server");
		assertTrue(log.crashed());
		assertEquals("[12:34:56] [Server thread/ERROR]: Encountered an unexpected exception\njava.lang.IllegalStateException: raté", log.lastWords());

		ServerLog calm = new ServerLog();
		calm.add("Cannot run server in a directory with ! or + in the pathname.");
		assertEquals("Cannot run server in a directory with ! or + in the pathname.", calm.lastWords());
	}

	@Test
	void cleansAndBoundsLines() throws IOException {
		String endless = "é".repeat(100_000);
		String text = "\u001B[31;1mrouge\u001B[0m §cvif\u0007\r\n\n\tdécalé\u200B\r" + endless + "\n\u001B]0;titre\u0007fin";
		List<News> news = new ArrayList<>();
		log.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), news::add);
		assertEquals(4, log.version());
		assertEquals("rouge vif", log.lines().get(0));
		assertEquals("    décalé", log.lines().get(1));
		assertEquals(ServerLog.LONGEST, log.lines().get(2).length());
		assertEquals("fin", log.lines().get(3));
		for (int i = 0; i < ServerLog.KEPT; i++) log.add("ligne " + i);
		assertEquals(ServerLog.KEPT, log.lines().size());
		assertEquals("ligne 0", log.lines().getFirst());
	}
}
