package portcraft.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Qui est relié à l'hôte, sous quel pseudo, et comment il coupe un ami sans l'aide du serveur. */
class HostGateTest {
	private static final Duration LIMIT = Duration.ofSeconds(20);

	static final Situation SITUATION = new Situation(767, "1.21.1", "fabric");
	static final Function<byte[], CompletableFuture<Boolean>> YES = card -> CompletableFuture.completedFuture(true);

	static CompletableFuture<byte[]> card() {
		return CompletableFuture.completedFuture(Card.pack(new byte[0]));
	}

	private final byte[] secret = Invite.newSecret();
	private final Set<String> banned = ConcurrentHashMap.newKeySet();
	@TempDir
	Path folder;

	private CompletableFuture<Doorman.Answer> ask(Guest guest) {
		return CompletableFuture.completedFuture(banned.contains(guest.id()) ? Doorman.Answer.BANNED : Doorman.Answer.ACCEPT);
	}

	private HostGate gate(ServerSocket game, Doorman doorman) throws IOException {
		return new HostGate(friend -> game.getLocalPort(), false, secret, doorman, card(), Offer.NOTHING);
	}

	/** La porte d'un serveur séparé, qui contrôle les pseudos. */
	private HostGate serverGate(ServerSocket game) throws IOException {
		return new HostGate(friend -> game.getLocalPort(), true, secret, this::ask, card(), Offer.NOTHING);
	}

	private static ServerSocket game() throws IOException {
		return new ServerSocket(0, 5, HostGate.THIS_PC);
	}

	private Link enter(HostGate gate, String name) throws IOException {
		return enter(gate, name, YES);
	}

	private Link enter(HostGate gate, String name, Function<byte[], CompletableFuture<Boolean>> review) throws IOException {
		byte[] session = Invite.newSecret();
		Link link = new Link(half(gate, SecureLink.TO_HOST, session), half(gate, SecureLink.TO_GUEST, session));
		Admission.request(link, Identity.loadOrCreate(folder.resolve(name)), name, SITUATION, () -> { }, review);
		return link;
	}

	private SecureLink half(HostGate gate, byte purpose, byte[] session) throws IOException {
		Socket socket = new Socket(HostGate.THIS_PC, gate.port());
		return SecureLink.connect(WebSocket.connect(socket, "test", SecureLink.path(secret)), secret, purpose, session);
	}

	private String idOf(String name) throws IOException {
		return Identity.idOf(Identity.loadOrCreate(folder.resolve(name)).publicKey());
	}

	private static Set<String> names(HostGate gate) {
		return gate.friends().stream().map(Guest::name).collect(Collectors.toSet());
	}

	private static void until(BooleanSupplier condition) throws InterruptedException {
		while (!condition.getAsBoolean()) Thread.sleep(5);
	}

	private static boolean ended(Link link) {
		try {
			return link.receiving().receive() == null;
		} catch (IOException e) {
			return true;
		}
	}

	@Test
	void theHostSeesWhoIsConnected() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = game(); HostGate gate = gate(game, this::ask)) {
				assertTrue(gate.friends().isEmpty());
				Link alex = enter(gate, "Alex");
				Link steve = enter(gate, "Steve");
				Link steveAgain = enter(gate, "Steve");
				until(() -> gate.friends().size() == 2);
				assertEquals(Set.of("Alex", "Steve"), names(gate));

				steve.close();
				alex.close();
				// Le faux jeu ferme ses connexions, comme le vrai quand un joueur s'en va.
				for (int i = 0; i < 3; i++) Thread.ofPlatform().daemon().start(closing(game.accept()));
				until(() -> names(gate).equals(Set.of("Steve")));
				steveAgain.close();
				until(() -> gate.friends().isEmpty());
			}
		});
	}

	private static Runnable closing(Socket player) {
		return () -> {
			try (player) {
				while (player.getInputStream().read() >= 0) { }
			} catch (IOException ignored) {
				// Partie finie.
			}
		};
	}

	@Test
	void someoneWaitingForAnAnswerIsNotConnected() {
		assertTimeoutPreemptively(LIMIT, () -> {
			CompletableFuture<Guest> asked = new CompletableFuture<>();
			CompletableFuture<Doorman.Answer> answer = new CompletableFuture<>();
			try (ServerSocket game = game(); HostGate gate = gate(game, guest -> { asked.complete(guest); return answer; })) {
				CompletableFuture<Link> entry = CompletableFuture.supplyAsync(() -> {
					try {
						return enter(gate, "Alex");
					} catch (IOException e) {
						throw new RuntimeException(e);
					}
				});
				asked.get();
				assertTrue(gate.friends().isEmpty());
				answer.complete(Doorman.Answer.ACCEPT);
				entry.get();
				until(() -> gate.friends().size() == 1);
			}
		});
	}

	@Test
	void aDisconnectedFriendLeavesTheGameAndTheOthersStay() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = game(); HostGate gate = gate(game, this::ask)) {
				Link alex = enter(gate, "Alex");
				try (Socket alexInGame = game.accept()) {
					Link steve = enter(gate, "Steve");
					try (Socket steveInGame = game.accept()) {
						until(() -> gate.friends().size() == 2);
						gate.disconnect("quelqu'un d'autre");
						assertEquals(2, gate.friends().size());

						gate.disconnect(idOf("Alex"));
						assertEquals(Set.of("Steve"), names(gate));
						assertEquals(-1, alexInGame.getInputStream().read());
						assertTrue(ended(alex));

						steve.sending().send(new byte[] {7}, 0, 1);
						assertEquals(7, steveInGame.getInputStream().read());
						steveInGame.getOutputStream().write(8);
						assertArrayEquals(new byte[] {8}, steve.receiving().receive());
						// Le port d'Alex n'est plus à personne une fois sa partie finie.
						int port = alexInGame.getPort();
						alexInGame.close();
						until(() -> gate.guestAt(port) == null);
					}
				}
			}
		});
	}

	/** Le partage s'arrête : celui que le jeu renvoie lit encore pourquoi, les autres sont coupés et plus personne n'entre. */
	@Test
	void aFriendBeingSentAwayStillReadsWhy() {
		assertTimeoutPreemptively(LIMIT, () -> {
			byte[] reason = "L'hôte a arrêté le partage.".getBytes(StandardCharsets.UTF_8);
			CompletableFuture<Doorman.Answer> late = new CompletableFuture<>();
			CompletableFuture<Boolean> asked = new CompletableFuture<>();
			try (ServerSocket game = game(); HostGate gate = gate(game, guest -> {
				if (!guest.name().equals("Lea")) return ask(guest);
				asked.complete(true);
				return late;
			}); Link alex = enter(gate, "Alex"); Socket alexInGame = game.accept(); Link bob = enter(gate, "Bob"); Socket bobInGame = game.accept()) {
				until(() -> gate.friends().size() == 2);
				CompletableFuture<Boolean> entered = CompletableFuture.supplyAsync(() -> {
					try (Link lea = enter(gate, "Lea")) {
						return true;
					} catch (IOException e) {
						return false;
					}
				});
				asked.get();
				gate.closeExcept(Set.of(idOf("Alex"), idOf("Lea")));
				late.complete(Doorman.Answer.ACCEPT);
				assertFalse(entered.get());
				assertTrue(ended(bob));
				assertThrows(IOException.class, () -> enter(gate, "Zoe"));
				alexInGame.getOutputStream().write(reason);
				alexInGame.shutdownOutput();
				assertArrayEquals(reason, alex.receiving().receive());
				assertTrue(ended(alex));
				alex.close();
				long start = System.nanoTime();
				gate.awaitEmpty(10_000);
				assertTrue(gate.friends().isEmpty() && System.nanoTime() - start < 9_000_000_000L);
				untouched(game);
			}
		});
	}

	@Test
	void aBannedFriendCannotComeBackButAKickedOneCan() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = game(); HostGate gate = gate(game, this::ask)) {
				Link first = enter(gate, "Alex");
				until(() -> gate.friends().size() == 1);
				gate.disconnect(idOf("Alex"));
				assertTrue(ended(first));
				assertTrue(gate.friends().isEmpty());

				Link again = enter(gate, "Alex");
				until(() -> gate.friends().size() == 1);
				banned.add(idOf("Alex"));
				gate.disconnect(idOf("Alex"));
				assertTrue(ended(again));
				PortcraftException refusal = assertThrows(PortcraftException.class, () -> enter(gate, "Alex"));
				assertEquals(PortcraftException.Reason.BANNED, refusal.reason());
				assertTrue(gate.friends().isEmpty());
			}
		});
	}

	/** Le portier dit oui, puis l'hôte bannit avant que l'ami soit relié au jeu. */
	@Test
	void aBanDuringTheAnswerStillCounts() {
		assertTimeoutPreemptively(LIMIT, () -> {
			CompletableFuture<HostGate> itself = new CompletableFuture<>();
			try (ServerSocket game = game(); HostGate gate = gate(game, guest -> {
				CompletableFuture<Doorman.Answer> answer = ask(guest);
				itself.join().disconnect(guest.id());
				return answer;
			})) {
				itself.complete(gate);
				assertThrows(PortcraftException.class, () -> enter(gate, "Alex"));
				game.setSoTimeout(150);
				assertThrows(IOException.class, game::accept);
				assertTrue(gate.friends().isEmpty());
			}
		});
	}

	// ---- La fiche de l'hôte ----

	private HostGate cardGate(ServerSocket game, CompletableFuture<byte[]> card) throws IOException {
		return new HostGate(friend -> game.getLocalPort(), false, secret, this::ask, card, Offer.NOTHING);
	}

	private static byte[] noise(int length) {
		byte[] noise = new byte[length];
		new Random(1).nextBytes(noise);
		return noise;
	}

	/** Un ami en train de lire la fiche, sur son propre fil. */
	private final class Reader {
		final CompletableFuture<Boolean> choice = new CompletableFuture<>();
		final CompletableFuture<byte[]> card = new CompletableFuture<>();
		final CompletableFuture<Link> entry = new CompletableFuture<>();
		final Thread thread;

		Reader(HostGate gate, String name) {
			thread = Thread.ofPlatform().daemon().start(() -> {
				try {
					entry.complete(enter(gate, name, shown -> { card.complete(shown); return choice; }));
				} catch (IOException | RuntimeException e) {
					entry.completeExceptionally(e);
				}
			});
		}

		PortcraftException.Reason refusal() throws Exception {
			ExecutionException e = assertThrows(ExecutionException.class, entry::get);
			return assertInstanceOf(PortcraftException.class, e.getCause()).reason();
		}
	}

	private static void untouched(ServerSocket game) throws IOException {
		game.setSoTimeout(100);
		assertThrows(SocketTimeoutException.class, game::accept);
		game.setSoTimeout(0);
	}

	@Test
	void theCardArrivesWholeAndTheHostKnowsHowTheFriendPlays() {
		assertTimeoutPreemptively(LIMIT, () -> {
			for (byte[] content : List.of(new byte[0], new byte[] {7}, noise(250_000), new byte[Card.MAX_CONTENT])) {
				CompletableFuture<Guest> asked = new CompletableFuture<>();
				try (ServerSocket game = game(); HostGate gate = new HostGate(friend -> game.getLocalPort(), false, secret,
						guest -> { asked.complete(guest); return ask(guest); }, CompletableFuture.completedFuture(Card.pack(content)), Offer.NOTHING)) {
					CompletableFuture<byte[]> shown = new CompletableFuture<>();
					enter(gate, "Alex", card -> { shown.complete(card); return CompletableFuture.completedFuture(true); }).close();
					assertArrayEquals(content, shown.get());
					assertEquals(new Guest(idOf("Alex"), "Alex", SITUATION), asked.get());
				}
			}
		});
	}

	@Test
	void theGameOpensOnlyOnceTheFriendHasSaidYes() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = game(); HostGate gate = cardGate(game, card())) {
				// Plus de lecteurs que de places dans la file des demandes : lire la fiche n'en occupe aucune.
				Reader[] readers = new Reader[10];
				for (int i = 0; i < readers.length; i++) readers[i] = new Reader(gate, "Ami" + i);
				for (Reader reader : readers) assertEquals(0, reader.card.get().length);
				untouched(game);
				assertTrue(gate.friends().isEmpty());

				readers[3].choice.complete(true);
				Link link = readers[3].entry.get();
				try (Socket inGame = game.accept()) {
					until(() -> names(gate).equals(Set.of("Ami3")));
					link.sending().send(new byte[] {7}, 0, 1);
					assertEquals(7, inGame.getInputStream().read());
				}
			}
		});
	}

	@Test
	void oneFriendCannotTakeEveryPlaceByNeverAnswering() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = game(); HostGate gate = cardGate(game, card())) {
				Reader last = null;
				// Plus que de places : chaque nouvelle lecture du même ami ferme la précédente.
				for (int i = 0; i < 70; i++) {
					Reader next = new Reader(gate, "Alex");
					next.card.get();
					if (last != null) assertEquals(PortcraftException.Reason.INVITE_EXPIRED, last.refusal());
					last = next;
				}
				assertFalse(last.entry.isDone());
				enter(gate, "Steve");
				until(() -> names(gate).equals(Set.of("Steve")));
				last.choice.complete(true);
				last.entry.get();
				until(() -> gate.friends().size() == 2);
			}
		});
	}

	@Test
	void aFriendCanGiveUpAfterReading() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = game(); HostGate gate = cardGate(game, card())) {
				Reader no = new Reader(gate, "Alex"), cancelled = new Reader(gate, "Steve"), interrupted = new Reader(gate, "Zoe"), crashed = new Reader(gate, "Bob");
				for (Reader reader : List.of(no, cancelled, interrupted, crashed)) reader.card.get();
				no.choice.complete(false);
				assertEquals(PortcraftException.Reason.DECLINED, no.refusal());
				cancelled.choice.cancel(false);
				assertEquals(PortcraftException.Reason.DECLINED, cancelled.refusal());
				interrupted.thread.interrupt();
				assertThrows(ExecutionException.class, interrupted.entry::get);
				assertTrue(interrupted.choice.isCancelled());
				crashed.choice.completeExceptionally(new IllegalStateException("écran"));
				assertThrows(ExecutionException.class, crashed.entry::get);
				untouched(game);
				// Il a déjà été accepté : il revient quand il veut.
				enter(gate, "Alex").close();
			}
		});
	}

	@Test
	void aFriendWhoReadsForTooLongIsTold() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = game(); HostGate gate = cardGate(game, card())) {
				gate.reviewMillis = 100;
				Reader reader = new Reader(gate, "Alex");
				assertEquals(PortcraftException.Reason.TOO_SLOW, reader.refusal());
				assertTrue(reader.choice.isCancelled());
				untouched(game);
			}
		});
	}

	@Test
	void readingEndsWhenTheHostStopsOrBans() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = game(); HostGate gate = cardGate(game, card())) {
				Reader alex = new Reader(gate, "Alex"), steve = new Reader(gate, "Steve");
				alex.card.get();
				steve.card.get();
				gate.disconnect(idOf("Alex"));
				assertEquals(PortcraftException.Reason.INVITE_EXPIRED, alex.refusal());
				assertTrue(alex.choice.isCancelled());
				assertFalse(steve.choice.isDone());
				gate.close();
				assertEquals(PortcraftException.Reason.INVITE_EXPIRED, steve.refusal());
				assertTrue(steve.choice.isCancelled());
				untouched(game);
			}
		});
	}

	@Test
	void aCardThatCannotBePreparedIsEmpty() {
		assertThrows(IllegalArgumentException.class, () -> Card.pack(noise(Card.MAX_PACKED)));
		assertThrows(IllegalArgumentException.class, () -> Card.pack(new byte[Card.MAX_CONTENT + 1]));
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = game(); HostGate gate = cardGate(game, CompletableFuture.failedFuture(new IllegalStateException("disque")))) {
				Reader reader = new Reader(gate, "Alex");
				assertEquals(0, reader.card.get().length);
				reader.choice.complete(true);
				reader.entry.get().close();
			}
		});
	}

	@Test
	void hostileCardsAreRefusedWithoutFillingMemory() {
		byte[] bomb = Card.pack(new byte[Card.MAX_CONTENT]);
		byte[] whole = Card.pack(noise(1000));
		List<byte[]> hostile = List.of(
				ByteBuffer.wrap(bomb.clone()).putInt(0, 10).array(),
				ByteBuffer.wrap(bomb.clone()).putInt(0, Card.MAX_CONTENT + 1).array(),
				ByteBuffer.wrap(bomb.clone()).putInt(0, Card.MAX_CONTENT - 1).array(),
				ByteBuffer.wrap(whole.clone()).putInt(0, 1001).array(),
				ByteBuffer.wrap(whole.clone()).putInt(0, -1).array(),
				Arrays.copyOf(whole, whole.length - 1), Arrays.copyOf(whole, whole.length + 1),
				new byte[0], new byte[4], join(new byte[4], noise(50)), new byte[Card.MAX_PACKED + 1]);
		assertTimeoutPreemptively(LIMIT, () -> {
			for (int i = 0; i < hostile.size(); i++) {
				byte[] card = hostile.get(i);
				String which = "fiche " + i;
				assertThrows(IOException.class, () -> Card.unpack(card), which);
				try (ServerSocket game = game(); HostGate gate = cardGate(game, CompletableFuture.completedFuture(card))) {
					Reader reader = new Reader(gate, "Alex");
					assertEquals(PortcraftException.Reason.OTHER_MOD_VERSION, reader.refusal(), which);
					assertFalse(reader.card.isDone(), which);
				}
			}
		});
	}

	// ---- Le pseudo, sur un serveur séparé ----

	private static byte[] join(byte[]... parts) {
		ByteArrayOutputStream all = new ByteArrayOutputStream();
		for (byte[] part : parts) all.writeBytes(part);
		return all.toByteArray();
	}

	private static byte[] number(int value) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (; (value & ~0x7F) != 0; value >>>= 7) out.write(value & 0x7F | 0x80);
		out.write(value);
		return out.toByteArray();
	}

	private static byte[] text(String text) {
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		return join(number(bytes.length), bytes);
	}

	private static byte[] packet(byte[]... parts) {
		byte[] body = join(new byte[] {0}, join(parts));
		return join(number(body.length), body);
	}

	private static byte[] handshake(String host, int intent) {
		return packet(number(767), text(host), new byte[] {0x63, (byte) 0xDD}, number(intent));
	}

	private static byte[] login(String name) {
		return packet(text(name), new byte[16]);
	}

	@Test
	void theFirstPacketsAreReadOnlyOnceComplete() throws IOException {
		for (int intent = 1; intent <= 3; intent++) {
			// Un numéro de version d'essai, comme ceux des versions de développement, prend cinq octets.
			byte[] whole = join(packet(number(0x40000123), text("127.0.0.1"), new byte[2], number(intent)), intent == 1 ? new byte[0] : login("Alex"));
			for (int length = 0; length < whole.length; length++) assertNull(Greeting.read(Arrays.copyOf(whole, length)));
			assertEquals(intent == 1 ? null : "Alex", Greeting.read(whole).name());
			assertEquals(intent == 1 ? null : "Alex", Greeting.read(join(whole, new byte[] {1, 2, 3})).name());
		}
		assertEquals("Alex", Greeting.read(join(handshake("a".repeat(1024), 2), login("Alex"))).name());
		assertEquals("Alex", Greeting.read(join(handshake("127.0.0.1\0FML3\0", 2), login("Alex"))).name());
	}

	@Test
	void hostileFirstPacketsAreRefused() {
		byte[] hello = handshake("127.0.0.1", 2);
		List<byte[]> attacks = List.of(
				new byte[] {0},
				new byte[] {(byte) 0xFE, 1, (byte) 0xFA},
				new byte[] {-1, -1, -1},
				new byte[] {(byte) 0x80, 0},
				number(4000),
				new byte[] {2, 1, 0},
				new byte[] {1, 0},
				packet(number(767), number(-1), new byte[8]),
				packet(number(767), number(200), new byte[8]),
				packet(new byte[] {-1, -1, -1, -1, 0x7F}, text("a"), new byte[2], number(2)),
				packet(new byte[] {(byte) 0x85, 0}, text("a"), new byte[2], number(2)),
				packet(number(767), text("a"), new byte[2], number(2), new byte[1]),
				handshake("127.0.0.1", 0), handshake("127.0.0.1", 4),
				// L'identité qu'un proxy ajouterait : adresse, puis UUID, puis apparence.
				handshake("127.0.0.1\0" + "1.2.3.4\0" + "0".repeat(32), 2), handshake("127.0.0.1\0" + "1.2.3.4\0" + "0".repeat(32) + "\0[]", 3),
				join(hello, number(500)),
				join(hello, packet(text("Alex"), new byte[15])),
				join(hello, packet(text("Alex"), new byte[17])),
				join(hello, packet(new byte[] {(byte) 0x84, 0}, "Alex".getBytes(StandardCharsets.UTF_8), new byte[16])));
		for (int i = 0; i < attacks.size(); i++) {
			byte[] attack = attacks.get(i);
			assertThrows(IOException.class, () -> Greeting.read(attack), "attaque " + i);
		}
	}

	@Test
	void theAnnouncedNameEntersTheServerUntouched() {
		assertTimeoutPreemptively(LIMIT, () -> {
			for (int intent = 1; intent <= 3; intent++) {
				byte[] sent = join(handshake("127.0.0.1", intent), login("Alex"), new byte[] {9, 8, 7});
				try (ServerSocket game = game(); HostGate gate = serverGate(game); Link alex = enter(gate, "Alex"); Socket inGame = game.accept()) {
					// En miettes, puis d'un bloc.
					for (int i = 0; i < 20; i++) alex.sending().send(sent, i, 1);
					alex.sending().send(sent, 20, sent.length - 20);
					assertArrayEquals(sent, inGame.getInputStream().readNBytes(sent.length));
					until(() -> gate.friends().size() == 1);
					inGame.getOutputStream().write(5);
					assertArrayEquals(new byte[] {5}, alex.receiving().receive());
				}
			}
		});
	}

	@Test
	void anotherNameNeverReachesTheServerAndTheFriendIsTold() {
		assertTimeoutPreemptively(LIMIT, () -> {
			for (int intent = 2; intent <= 3; intent++) {
				for (String name : new String[] {"Hote", "alex", "Alex2"}) {
					try (ServerSocket game = game(); HostGate gate = serverGate(game); Link alex = enter(gate, "Alex"); Socket inGame = game.accept()) {
						byte[] sent = join(handshake("127.0.0.1", intent), login(name));
						alex.sending().send(sent, 0, sent.length);
						byte[] answer = alex.receiving().receive();
						String reason = new String(answer, 5, answer.length - 5, StandardCharsets.UTF_8);
						assertArrayEquals(packet(text(reason)), answer);
						assertTrue(reason.startsWith("{\"text\":\"") && reason.endsWith("\"}") && reason.contains("Your name"));
						assertNull(alex.receiving().receive());
						assertEquals(-1, inGame.getInputStream().read());
						assertTrue(gate.friends().isEmpty());
					}
				}
			}
		});
	}

	@Test
	void somethingElseThanMinecraftNeverReachesTheServer() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = game(); HostGate gate = serverGate(game); Link alex = enter(gate, "Alex"); Socket inGame = game.accept()) {
				alex.sending().send("GET / HTTP/1.1".getBytes(StandardCharsets.US_ASCII), 0, 14);
				assertTrue(ended(alex));
				assertEquals(-1, inGame.getInputStream().read());
			}
		});
	}

	@Test
	void aSilentFriendIsNotShownAsConnected() {
		assertTimeoutPreemptively(LIMIT, () -> {
			try (ServerSocket game = game(); HostGate gate = serverGate(game); Link alex = enter(gate, "Alex"); Socket inGame = game.accept()) {
				inGame.setSoTimeout(150);
				assertThrows(SocketTimeoutException.class, () -> inGame.getInputStream().read());
				assertTrue(gate.friends().isEmpty());
				gate.disconnect(idOf("Alex"));
				assertTrue(ended(alex));
			}
		});
	}

	/** Un serveur qui n'écoute pas sur ce PC : le partage s'arrête avant tout téléchargement et tout tunnel. */
	@Test
	void aServerThatDoesNotAnswerIsNotShared() {
		assertTimeoutPreemptively(LIMIT, () -> {
			int closed;
			try (ServerSocket game = game()) {
				closed = game.getLocalPort();
			}
			CompletableFuture<Boolean> interrupted = new CompletableFuture<>();
			HostSession session = HostSession.start(folder, closed, true, 767, "1.21.1", Invite.newWorld(), () -> {
				try {
					Thread.sleep(60_000);
				} catch (InterruptedException e) {
					interrupted.complete(true);
				}
				return new byte[0];
			}, this::ask, Offer.NOTHING);
			until(() -> session.phase() == HostSession.Phase.FAILED);
			assertEquals(PortcraftException.Reason.GAME_UNREACHABLE, session.failure().reason());
			// Inutile de finir la fiche d'un partage terminé.
			assertTrue(interrupted.get());
			assertTrue(session.friends().isEmpty());
			session.disconnect("personne");
			try (var files = java.nio.file.Files.list(folder)) {
				assertEquals(0, files.count());
			}
			session.stop();
		});
	}
}
