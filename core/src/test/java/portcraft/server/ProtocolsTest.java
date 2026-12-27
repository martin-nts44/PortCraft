package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ProtocolsTest {
	private static final int PAPER_1_21_1 = 767;
	/** Assez pour un PC chargé, assez peu pour que l'essai reste court. */
	private static final int SHORT = 400;

	private ServerSocket server;

	@AfterEach
	void stop() throws IOException {
		if (server != null) server.close();
	}

	/** Un faux serveur : d'après le numéro annoncé, les octets à répondre, ou {@code null} pour fermer sans rien dire. */
	private int serve(IntFunction<byte[]> answer) throws IOException {
		server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
		Thread.ofPlatform().daemon().start(() -> {
			while (!server.isClosed()) {
				Socket socket;
				try {
					socket = server.accept();
				} catch (IOException e) {
					return;
				}
				// Comme le jeu : une réponse lente n'en retarde aucune autre.
				Thread.ofVirtual().start(() -> answer(socket, answer));
			}
		});
		return server.getLocalPort();
	}

	private void answer(Socket accepted, IntFunction<byte[]> answer) {
		try (Socket socket = accepted) {
			DataInputStream in = new DataInputStream(socket.getInputStream());
			byte[] handshake = in.readNBytes(number(in));
			DataInputStream packet = new DataInputStream(new ByteArrayInputStream(handshake));
			assertEquals(0, packet.read());
			int protocol = number(packet);
			assertEquals("127.0.0.1", new String(packet.readNBytes(number(packet)), StandardCharsets.UTF_8));
			assertEquals(server.getLocalPort(), packet.readUnsignedShort());
			assertEquals(1, packet.read());
			assertEquals(0, packet.available());
			assertArrayEquals(new byte[] {1, 0}, in.readNBytes(2));
			byte[] bytes = answer.apply(protocol);
			if (bytes != null) socket.getOutputStream().write(bytes);
		} catch (IOException e) {
			// L'autre côté s'est lassé, ou l'essai est fini.
		}
	}

	private static int number(DataInputStream in) throws IOException {
		int value = 0;
		for (int i = 0; ; i++) {
			int part = in.readUnsignedByte();
			value |= (part & 0x7F) << 7 * i;
			if (part < 0x80) return value;
		}
	}

	private static byte[] packet(String text) {
		byte[] content = text.getBytes(StandardCharsets.UTF_8);
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.write(0);
		write(body, content.length);
		body.writeBytes(content);
		ByteArrayOutputStream all = new ByteArrayOutputStream();
		write(all, body.size());
		all.writeBytes(body.toByteArray());
		return all.toByteArray();
	}

	private static void write(ByteArrayOutputStream out, int number) {
		for (; number > 0x7F; number >>>= 7) out.write(number & 0x7F | 0x80);
		out.write(number);
	}

	/** L'icône rend une vraie réponse assez longue. */
	private static byte[] status(int protocol) {
		return packet("{\"description\":\"é\",\"favicon\":\"" + "a".repeat(9_000) + "\",\"version\":{\"name\":\"Paper\",\"protocol\":" + protocol + "}}");
	}

	private static List<Integer> range(int first, int last) {
		return IntStream.rangeClosed(first, last).boxed().toList();
	}

	@Test
	void knowsEveryVersion() {
		assertEquals(767, Protocols.of("1.21"));
		assertEquals(772, Protocols.of("1.21.8"));
		assertEquals(775, Protocols.of("26.1.1"));
		assertEquals(779, Protocols.of("26.4.1"));
		assertEquals(Protocols.UNKNOWN, Protocols.of("1.20.6"));
		assertEquals(Protocols.UNKNOWN, Protocols.of(null));
		assertEquals("1.21.1", Protocols.nameOf(767));
		assertEquals("26.4.1", Protocols.nameOf(779));
		assertEquals(List.of("26.1", "26.1.1", "26.1.2"), Protocols.versions(775));
		for (int unknown : new int[] {766, 780, 0, -1, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
			assertNull(Protocols.nameOf(unknown));
			assertEquals(List.of(), Protocols.versions(unknown));
		}
		assertEquals(Modrinth.VERSIONS, range(767, 779).stream().flatMap(protocol -> Protocols.versions(protocol).stream()).toList());
		// La même règle est écrite dans Setup : les deux ne doivent pas se contredire.
		for (String one : Modrinth.VERSIONS) {
			for (String other : Modrinth.VERSIONS) assertEquals(Setup.canJoin(one, other), Protocols.of(one) == Protocols.of(other), one + " et " + other);
		}
	}

	@Test
	void aPlainServerAcceptsOnlyItself() throws IOException {
		int port = serve(protocol -> status(PAPER_1_21_1));
		assertEquals(List.of(767), Protocols.accepted(port, 767));
		assertEquals(List.of(767), Protocols.accepted(port, Protocols.UNKNOWN));
	}

	@Test
	void aTranslatingServerSaysWhichOnes() throws IOException {
		int port = serve(protocol -> status(protocol >= 769 && protocol <= 779 ? protocol : protocol == 768 ? -1 : 774));
		assertEquals(range(769, 779), Protocols.accepted(port, 774));
		assertEquals(range(769, 779), Protocols.accepted(port, Protocols.UNKNOWN));
	}

	@Test
	void aLiarIsNotBelieved() throws IOException {
		// Celui-ci dit oui à tout.
		assertEquals(List.of(774), Protocols.accepted(serve(ProtocolsTest::status), 774));
		stop();
		// Celui-là affiche un message à la place de son numéro.
		assertEquals(List.of(774), Protocols.accepted(serve(protocol -> status(-1)), 774));
		stop();
		assertEquals(List.of(774), Protocols.accepted(serve(protocol -> status(767)), 774));
		stop();
		assertEquals(List.of(), Protocols.accepted(serve(protocol -> status(-1)), Protocols.UNKNOWN));
	}

	@Test
	void strangeAnswersAreIgnored() throws IOException {
		for (byte[] answer : new byte[][] {null, {}, {0}, {1, 1}, {-1, -1, -1, -1}, {5, 0, 100, 1, 1, 1}, packet(""), packet("[]"), packet("{\"version\":7}"),
				packet("{\"version\":{\"protocol\":\"x\"}}"), packet("{"), packet("a".repeat(200_000)), "HTTP/1.1 400 Bad Request\r\n\r\n".getBytes()}) {
			assertEquals(List.of(774), Protocols.accepted(serve(protocol -> answer), 774, SHORT));
			stop();
		}
		// Plus personne n'écoute.
		assertEquals(List.of(774), Protocols.accepted(server.getLocalPort(), 774, SHORT));
	}

	@Test
	void neverWaitsLongerThanPlanned() throws IOException {
		int silent = serve(protocol -> {
			pause(5_000);
			return null;
		});
		long start = System.nanoTime();
		assertEquals(List.of(774), Protocols.accepted(silent, 774, SHORT));
		assertTrue(System.nanoTime() - start < 3 * SHORT * 1_000_000L);
		stop();

		// Un seul numéro reste sans réponse : les autres n'en souffrent pas, et l'attente reste bornée.
		int partly = serve(protocol -> {
			if (protocol == 770) pause(5_000);
			return status(protocol <= 779 ? protocol : 774);
		});
		start = System.nanoTime();
		List<Integer> others = new ArrayList<>(range(767, 779));
		others.remove((Integer) 770);
		assertEquals(others, Protocols.accepted(partly, 774, SHORT));
		assertTrue(System.nanoTime() - start < 3 * SHORT * 1_000_000L);
	}

	@Test
	void aSlowServerLosesNoVersion() throws IOException {
		// Une par une, ces quatorze réponses dépasseraient largement le temps prévu.
		int port = serve(protocol -> {
			pause(200);
			return status(protocol <= 779 ? protocol : 774);
		});
		assertEquals(range(767, 779), Protocols.accepted(port, 774, 5 * SHORT));
	}

	@Test
	void aBrokenConnectionIsNotARefusal() throws IOException {
		Set<Integer> seen = ConcurrentHashMap.newKeySet();
		int port = serve(protocol -> seen.add(protocol) ? null : status(protocol <= 779 && protocol != 768 ? protocol : 774));
		List<Integer> all = new ArrayList<>(range(767, 779));
		// Celui-ci, lui, répond bien par un autre numéro.
		all.remove((Integer) 768);
		assertEquals(all, Protocols.accepted(port, 774));
	}

	private static void pause(long milliseconds) {
		try {
			Thread.sleep(milliseconds);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
