package portcraft.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tout le trajet sauf le relais : un faux serveur de jeu, la porte de l'hôte et un ami. */
class LinkTest {
	private static final Duration LIMIT = Duration.ofSeconds(20);
	private static final Doorman OPEN_DOOR = guest -> CompletableFuture.completedFuture(Doorman.Answer.ACCEPT);
	private final byte[] secret = Invite.newSecret();
	@TempDir
	Path folder;

	private HostGate gate(EchoGame game, Doorman doorman) throws IOException {
		return new HostGate(friend -> game.server.getLocalPort(), false, secret, doorman, HostGateTest.card(), Offer.NOTHING);
	}

	private Identity someone(String name) throws IOException {
		return Identity.loadOrCreate(folder.resolve(name));
	}

	/** Renvoie tout ce qu'il reçoit, puis « fin » quand l'ami a terminé. */
	private static final class EchoGame implements AutoCloseable {
		final ServerSocket server = new ServerSocket(0, 50, HostGate.THIS_PC);
		final AtomicInteger visits = new AtomicInteger();

		EchoGame() throws IOException {
			Thread.ofPlatform().daemon().start(() -> {
				while (true) {
					try {
						Socket socket = server.accept();
						visits.incrementAndGet();
						Thread.ofPlatform().daemon().start(() -> {
							try (socket) {
								socket.getInputStream().transferTo(socket.getOutputStream());
								socket.getOutputStream().write("fin".getBytes(StandardCharsets.UTF_8));
							} catch (IOException ignored) { }
						});
					} catch (IOException e) {
						return;
					}
				}
			});
		}

		@Override
		public void close() throws IOException {
			server.close();
		}
	}

	private static Socket local(int port) throws IOException {
		return new Socket(HostGate.THIS_PC, port);
	}

	private SecureLink half(HostGate gate, byte[] with, byte purpose, byte[] session) throws IOException {
		return SecureLink.connect(knock(gate.port()), with, purpose, session);
	}

	private WebSocket knock(int port) throws IOException {
		return WebSocket.connect(local(port), "test", SecureLink.path(secret));
	}

	/** Un ami relié, mais qui ne s'est pas encore présenté. */
	private Link link(HostGate gate) throws IOException {
		byte[] session = Invite.newSecret();
		return new Link(half(gate, secret, SecureLink.TO_HOST, session), half(gate, secret, SecureLink.TO_GUEST, session));
	}

	private Link guest(HostGate gate) throws IOException {
		Link link = link(gate);
		Admission.request(link, someone("alex"), "Alex", HostGateTest.SITUATION, () -> { }, HostGateTest.YES);
		return link;
	}

	private static PortcraftException.Reason refusal(org.junit.jupiter.api.function.Executable entry) {
		return assertThrows(PortcraftException.class, entry).reason();
	}

	@Test
	void carriesEveryByteBothWaysAndEndsCleanly() {
		assertTimeoutPreemptively(LIMIT, () -> {
			byte[] sent = new byte[5_000_000];
			new Random(1).nextBytes(sent);
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, OPEN_DOOR);
					ServerSocket door = new ServerSocket(0, 5, HostGate.THIS_PC)) {
				CompletableFuture<Void> relay = CompletableFuture.runAsync(() -> {
					try {
						Relay.run(door.accept(), guest(gate));
					} catch (IOException e) {
						throw new RuntimeException(e);
					}
				});
				try (Socket minecraft = local(door.getLocalPort())) {
					Thread.ofPlatform().daemon().start(() -> {
						try {
							minecraft.getOutputStream().write(sent);
							minecraft.shutdownOutput();
						} catch (IOException ignored) { }
					});
					ByteArrayOutputStream received = new ByteArrayOutputStream();
					minecraft.getInputStream().transferTo(received);
					byte[] all = received.toByteArray();
					assertArrayEquals(sent, Arrays.copyOf(all, sent.length));
					assertEquals("fin", new String(all, sent.length, all.length - sent.length, StandardCharsets.UTF_8));
				}
				relay.get();
			}
		});
	}

	@Test
	void wrongSecretNeverReachesTheGame() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, OPEN_DOOR)) {
				PortcraftException e = assertThrows(PortcraftException.class, () -> half(gate, Invite.newSecret(), SecureLink.TO_HOST, Invite.newSecret()));
				assertEquals(PortcraftException.Reason.INVITE_EXPIRED, e.reason());
				Thread.sleep(200);
				assertEquals(0, game.visits.get());
			}
		});
	}

	/** Un ami dont le Portcraft parle autrement, puis un hôte : chacun doit le comprendre, et non croire l'invitation périmée. */
	@Test
	void anotherVersionOfTheModIsNamedAsSuch() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, OPEN_DOOR)) {
				for (int length : new int[] {1, 50, 200}) {
					WebSocket old = knock(gate.port());
					byte[] hello = new byte[length];
					hello[0] = 2;
					old.send(hello, 0, length);
					byte[] answer = old.receive();
					assertEquals(1, answer.length);
					assertNotEquals(2, answer[0]);
					assertNull(old.receive());
				}
				assertEquals(0, game.visits.get());
			}
			try (ServerSocket door = new ServerSocket(0, 5, HostGate.THIS_PC)) {
				Thread.ofPlatform().daemon().start(() -> {
					try {
						WebSocket host = WebSocket.accept(door.accept(), SecureLink.path(secret), Offer.NOTHING);
						host.receive();
						host.send(new byte[] {99}, 0, 1);
					} catch (IOException ignored) { }
				});
				assertEquals(PortcraftException.Reason.OTHER_MOD_VERSION,
						refusal(() -> SecureLink.connect(knock(door.getLocalPort()), secret, SecureLink.TO_HOST, Invite.newSecret())));
			}
		});
	}

	@Test
	void probeChecksTheTunnelWithoutJoining() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, OPEN_DOOR)) {
				half(gate, secret, SecureLink.PROBE, Invite.newSecret()).close();
				Thread.sleep(200);
				assertEquals(0, game.visits.get());
			}
		});
	}

	@Test
	void oneWayAloneNeverReachesTheGame() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, OPEN_DOOR)) {
				byte[] session = Invite.newSecret();
				half(gate, secret, SecureLink.TO_HOST, session);
				half(gate, secret, SecureLink.TO_HOST, session);
				half(gate, secret, SecureLink.TO_GUEST, Invite.newSecret());
				Thread.sleep(300);
				assertEquals(0, game.visits.get());
			}
		});
	}

	@Test
	void theHostDecidesAndTheFriendIsTold() {
		assertTimeoutPreemptively(LIMIT, () -> {
			CompletableFuture<Guest> asked = new CompletableFuture<>();
			CompletableFuture<Doorman.Answer> answer = new CompletableFuture<>();
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, guest -> { asked.complete(guest); return answer; })) {
				CompletableFuture<Boolean> waiting = new CompletableFuture<>();
				Link link = link(gate);
				CompletableFuture<Void> entry = CompletableFuture.runAsync(() -> {
					try {
						Admission.request(link, someone("alex"), "Alex", HostGateTest.SITUATION, () -> waiting.complete(true), HostGateTest.YES);
					} catch (IOException e) {
						throw new RuntimeException(e);
					}
				});
				assertTrue(waiting.get());
				assertEquals("Alex", asked.get().name());
				assertEquals(Identity.idOf(someone("alex").publicKey()), asked.get().id());
				assertFalse(entry.isDone());
				assertEquals(0, game.visits.get());
				answer.complete(Doorman.Answer.ACCEPT);
				entry.get();
				link.sending().send(new byte[] {5}, 0, 1);
				assertArrayEquals(new byte[] {5}, link.receiving().receive());
			}
		});
	}

	@Test
	void refusedAndBannedFriendsStayOut() {
		assertTimeoutPreemptively(LIMIT, () -> {
			for (Doorman.Answer answer : new Doorman.Answer[] {Doorman.Answer.REFUSE, Doorman.Answer.BANNED}) {
				try (EchoGame game = new EchoGame(); HostGate gate = gate(game, guest -> CompletableFuture.completedFuture(answer))) {
					assertEquals(answer == Doorman.Answer.BANNED ? PortcraftException.Reason.BANNED : PortcraftException.Reason.REFUSED,
							refusal(() -> guest(gate)));
					assertEquals(0, game.visits.get());
				}
			}
		});
	}

	@Test
	void aFriendWhoGivesUpIsRemovedFromTheRequests() {
		assertTimeoutPreemptively(LIMIT, () -> {
			CompletableFuture<Doorman.Answer> answer = new CompletableFuture<>();
			CompletableFuture<Boolean> waiting = new CompletableFuture<>();
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, guest -> answer)) {
				Thread friend = Thread.ofPlatform().daemon().start(() -> {
					try (Link link = link(gate)) {
						Admission.request(link, someone("alex"), "Alex", HostGateTest.SITUATION, () -> waiting.complete(true), HostGateTest.YES);
					} catch (IOException expected) { }
				});
				waiting.get();
				friend.interrupt();
				assertThrows(java.util.concurrent.CancellationException.class, answer::get);
			}
		});
	}

	@Test
	void theHostKnowsWhoIsBehindEachConnection() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = new ServerSocket(0, 5, HostGate.THIS_PC);
					HostGate gate = new HostGate(friend -> game.getLocalPort(), false, secret, OPEN_DOOR, HostGateTest.card(), Offer.NOTHING)) {
				CompletableFuture<Link> entry = CompletableFuture.supplyAsync(() -> {
					try {
						return guest(gate);
					} catch (IOException e) {
						throw new RuntimeException(e);
					}
				});
				try (Socket seen = game.accept()) {
					entry.get();
					assertEquals("Alex", gate.guestAt(seen.getPort()).name());
					assertNull(gate.guestAt(1));
					entry.get().close();
				}
			}
		});
	}

	@Test
	void nobodyCanPretendToBeAnotherFriend() {
		assertTimeoutPreemptively(LIMIT, () -> {
			AtomicInteger asked = new AtomicInteger();
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, guest -> { asked.incrementAndGet(); return OPEN_DOOR.ask(guest); })) {
				Identity alex = someone("alex"), thief = someone("voleur");
				Link used = link(gate);
				byte[] said = new byte[Identity.PUBLIC_BYTES + Identity.SIGNATURE_BYTES + 4];
				System.arraycopy(alex.publicKey(), 0, said, 0, Identity.PUBLIC_BYTES);
				System.arraycopy("Alex".getBytes(StandardCharsets.US_ASCII), 0, said, said.length - 4, 4);
				// Signé par la mauvaise clé, puis par la bonne mais pour un autre message.
				for (byte[] proof : new byte[][] {thief.sign("n'importe quoi".getBytes(StandardCharsets.UTF_8)), alex.sign(new byte[] {1})}) {
					System.arraycopy(proof, 0, said, Identity.PUBLIC_BYTES, Identity.SIGNATURE_BYTES);
					Link link = link(gate);
					link.sending().send(said, 0, said.length);
					boolean out;
					try {
						out = link.receiving().receive() == null;
					} catch (IOException e) {
						out = true;
					}
					assertTrue(out);
				}
				assertEquals(0, asked.get());
				used.close();
			}
		});
	}

	@Test
	void theInvitePageExplainsAndOffersTheMod() {
		assertTimeoutPreemptively(LIMIT, () -> {
			byte[] mod = {'P', 'K', 3, 4, 0, -1};
			Path jar = Files.write(folder.resolve("mod.jar"), mod);
			for (Path offered : new Path[] {jar, null}) {
				try (EchoGame game = new EchoGame(); HostGate gate = new HostGate(friend -> game.server.getLocalPort(), false, secret, OPEN_DOOR, HostGateTest.card(), new Offer(offered, offered == null ? "neoforge" : "forge"))) {
					HttpURLConnection page = open(gate, "/i");
					String text = new String(page.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
					assertTrue(text.contains("fabricmc.net") && text.contains("Copier l'invitation"));
					assertTrue(text.contains("Fabric ou NeoForge") && text.contains("Portcraft compare les tiens à ceux de ton ami") && text.contains("Il faut la version 1.3.0"));
					assertFalse(text.contains("modpack"));
					assertEquals(offered != null, text.contains("data-mod=\"/portcraft.jar\""));
					assertTrue(text.contains(offered == null ? "data-loader=\"neoforge\"" : "data-loader=\"forge\""));
					assertEquals("no-store", page.getHeaderField("Cache-Control"));
					HttpURLConnection file = open(gate, "/portcraft.jar");
					assertEquals(offered == null ? 404 : 200, file.getResponseCode());
					if (offered != null) assertArrayEquals(mod, file.getInputStream().readAllBytes());
					assertEquals(404, open(gate, "/i/../secret").getResponseCode());
					assertEquals(0, game.visits.get());
				}
			}
		});
	}

	private static HttpURLConnection open(HostGate gate, String path) throws IOException {
		return (HttpURLConnection) URI.create("http://127.0.0.1:" + gate.port() + path).toURL().openConnection();
	}

	@Test
	void severalFriendsPlayAtOnce() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, OPEN_DOOR)) {
				Link[] friends = new Link[8];
				for (int i = 0; i < friends.length; i++) friends[i] = guest(gate);
				for (int i = 0; i < friends.length; i++) friends[i].sending().send(new byte[] {(byte) i, 1}, 0, 2);
				for (int i = 0; i < friends.length; i++) assertArrayEquals(new byte[] {(byte) i, 1}, friends[i].receiving().receive());
				assertEquals(8, game.visits.get());
			}
		});
	}

	@Test
	void withoutTheInviteTheDoorDoesNotExist() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, OPEN_DOOR)) {
				PortcraftException e = assertThrows(PortcraftException.class,
						() -> WebSocket.connect(local(gate.port()), "test", SecureLink.path(Invite.newSecret())));
				assertEquals(PortcraftException.Reason.INVITE_EXPIRED, e.reason());
			}
		});
	}

	@Test
	void stallingVisitorsAreThrownOutAndFriendsStillGetIn() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, OPEN_DOOR)) {
				WebSocket[] crowd = new WebSocket[32];
				for (int i = 0; i < crowd.length; i++) crowd[i] = knock(gate.port());
				long start = System.nanoTime();
				while (System.nanoTime() - start < 11_000_000_000L) {
					for (WebSocket visitor : crowd) {
						try {
							visitor.ping();
						} catch (IOException expectedOnceThrownOut) { }
					}
					Thread.sleep(500);
				}
				Link friend = guest(gate);
				friend.sending().send(new byte[] {1}, 0, 1);
				assertArrayEquals(new byte[] {1}, friend.receiving().receive());
			}
		});
	}

	@Test
	void oversizedOrMalformedFramesEndTheVisit() {
		assertTimeoutPreemptively(LIMIT, () -> {
			byte[][] attacks = {
				{(byte) 0x82, (byte) 0xFE, 0x10, 0x00, 0, 0, 0, 0},
				{0x02, (byte) 0x81, 0, 0, 0, 0, 1, (byte) 0x80, (byte) 0xFF, 0x7F, -1, -1, -1, -1, -1, -1, -1, 0, 0, 0, 0},
				{(byte) 0x89, (byte) 0xFE, 0x00, (byte) 0x80, 0, 0, 0, 0},
				{(byte) 0x80, (byte) 0x80, 0, 0, 0, 0},
			};
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, OPEN_DOOR)) {
				for (byte[] attack : attacks) {
					Socket socket = local(gate.port());
					WebSocket.connect(socket, "test", SecureLink.path(secret));
					long start = System.nanoTime();
					socket.getOutputStream().write(attack);
					try {
						while (socket.getInputStream().read() >= 0) { }
					} catch (IOException resetIsFine) { }
					assertTrue(System.nanoTime() - start < 3_000_000_000L, "visite non interrompue");
				}
				guest(gate).close();
			}
		});
	}

	@Test
	void replayedOrSwappedMessagesAreRefused() {
		assertTimeoutPreemptively(LIMIT, () -> {
			for (boolean replay : new boolean[] {true, false}) {
				try (ServerSocket door = new ServerSocket(0, 5, HostGate.THIS_PC);
						ServerSocket relay = new ServerSocket(0, 5, HostGate.THIS_PC)) {
					CompletableFuture<SecureLink> host = CompletableFuture.supplyAsync(() -> {
						try {
							return SecureLink.accept(WebSocket.accept(door.accept(), SecureLink.path(secret), Offer.NOTHING), secret);
						} catch (IOException e) {
							throw new RuntimeException(e);
						}
					});
					// Un relais malveillant, qui voit chaque message chiffré et choisit quoi transmettre.
					Thread.ofPlatform().daemon().start(() -> {
						try {
							WebSocket guestSide = WebSocket.accept(relay.accept(), SecureLink.path(secret), Offer.NOTHING);
							WebSocket hostSide = knock(door.getLocalPort());
							guestSide.trust();
							hostSide.trust();
							pass(guestSide, hostSide);
							pass(hostSide, guestSide);
							pass(guestSide, hostSide);
							byte[] first = guestSide.receive();
							byte[] second = guestSide.receive();
							if (replay) hostSide.send(first, 0, first.length);
							else hostSide.send(second, 0, second.length);
							hostSide.send(first, 0, first.length);
						} catch (IOException ignored) { }
					});
					SecureLink guest = SecureLink.connect(knock(relay.getLocalPort()), secret, SecureLink.TO_HOST, Invite.newSecret());
					guest.send(new byte[] {1}, 0, 1);
					guest.send(new byte[] {2}, 0, 1);
					if (replay) assertArrayEquals(new byte[] {1}, host.get().receive());
					assertThrows(IOException.class, () -> host.get().receive());
				}
			}
		});
	}

	private static void pass(WebSocket from, WebSocket to) throws IOException {
		byte[] message = from.receive();
		to.send(message, 0, message.length);
	}

	@Test
	void ordinaryVisitorsGetNothing() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (EchoGame game = new EchoGame(); HostGate gate = gate(game, OPEN_DOOR);
					Socket browser = local(gate.port())) {
				browser.getOutputStream().write("GET / HTTP/1.1\r\nHost: x\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
				String answer = new String(browser.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
				assertTrue(answer.startsWith("HTTP/1.1 404"));
				assertEquals(0, game.visits.get());
			}
		});
	}

	@Test
	void alteredTrafficIsRefused() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket door = new ServerSocket(0, 5, HostGate.THIS_PC)) {
				CompletableFuture<SecureLink> host = CompletableFuture.supplyAsync(() -> {
					try {
						return SecureLink.accept(WebSocket.accept(door.accept(), SecureLink.path(secret), Offer.NOTHING), secret);
					} catch (IOException e) {
						throw new RuntimeException(e);
					}
				});
				WebSocket raw = knock(door.getLocalPort());
				SecureLink guest = SecureLink.connect(raw, secret, SecureLink.TO_HOST, Invite.newSecret());
				byte[] hello = "bonjour".getBytes(StandardCharsets.UTF_8);
				guest.send(hello, 0, hello.length);
				assertArrayEquals(hello, host.get().receive());
				raw.send(new byte[40], 0, 40);
				assertThrows(IOException.class, () -> host.get().receive());
			}
		});
	}

	@Test
	void noticesWhenTheLinkFallsBehind() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket door = new ServerSocket(0, 5, HostGate.THIS_PC)) {
				CompletableFuture<WebSocket> accepted = CompletableFuture.supplyAsync(() -> {
					try {
						return WebSocket.accept(door.accept(), SecureLink.path(secret), Offer.NOTHING);
					} catch (IOException e) {
						throw new RuntimeException(e);
					}
				});
				WebSocket guest = knock(door.getLocalPort());
				WebSocket host = accepted.get();
				assertEquals(0, host.waitingNanos(), "rien n'est encore mesuré");
				assertEquals(-1, host.tripMillis(), "rien n'est encore mesuré");
				Thread.ofPlatform().daemon().start(() -> {
					try {
						while (host.receive() != null) { }
					} catch (IOException ended) { }
				});
				// Un ami qui répond aussitôt, sauf après chaque message : il fait alors autre chose un moment, comme une liaison encombrée.
				Thread.ofPlatform().daemon().start(() -> {
					try {
						while (guest.receive() != null) Thread.sleep(400);
					} catch (IOException | InterruptedException ended) { }
				});
				for (int i = 0; i < 5; i++) {
					host.measure();
					Thread.sleep(30);
				}
				assertTrue(host.waitingNanos() < 100_000_000L, "la liaison est libre : " + host.waitingNanos());
				assertTrue(host.tripMillis() >= 1 && host.tripMillis() < 100, "" + host.tripMillis());
				host.send(new byte[] {1}, 0, 1);
				host.measure();
				host.measure();
				Thread.sleep(250);
				assertTrue(host.waitingNanos() > 150_000_000L, "le retard se voit avant même la réponse : " + host.waitingNanos());
				assertTrue(host.tripMillis() > 150, "et dans les ms aussi : " + host.tripMillis());
				Thread.sleep(300);
				host.measure();
				Thread.sleep(50);
				assertTrue(host.waitingNanos() < 100_000_000L, "et disparaît ensuite : " + host.waitingNanos());
			}
		});
	}

	@Test
	void closingTheGateDisconnectsEveryone() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (EchoGame game = new EchoGame()) {
				HostGate gate = gate(game, OPEN_DOOR);
				Link guest = guest(gate);
				guest.sending().send(new byte[] {7}, 0, 1);
				assertArrayEquals(new byte[] {7}, guest.receiving().receive());
				gate.close();
				boolean ended;
				try {
					ended = guest.receiving().receive() == null;
				} catch (IOException e) {
					ended = true;
				}
				assertTrue(ended);
				assertThrows(IOException.class, () -> guest(gate));
			}
		});
	}
}
