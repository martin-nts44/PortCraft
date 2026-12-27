package portcraft.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

/**
 * Ce qui se passe entre la liaison chiffrée et l'entrée en jeu : l'ami se présente, l'hôte l'accepte ou non puis lui montre sa
 * fiche, et l'ami dit s'il veut toujours entrer.
 */
final class Admission {
	private static final byte WAIT = 1;
	private static final byte WELCOME = 2;
	private static final byte REFUSED = 3;
	private static final byte BANNED = 4;
	private static final byte NO_ANSWER = 5;
	private static final byte ACCEPTED = 6;
	private static final byte TOO_SLOW = 7;
	/** Le seul mot de l'ami : il a lu la fiche et entre. */
	private static final byte ENTER = 8;

	private static final int HEADER = Identity.PUBLIC_BYTES + Identity.SIGNATURE_BYTES;
	/** Clé, preuve, protocole, version, chargeur et pseudo. */
	private static final int MAX_INTRODUCTION = HEADER + 4 + 1 + 40 + 1 + 16 + 16;
	private static final long INTRODUCTION_SECONDS = 10;
	private static final long DECISION_SECONDS = 120;
	private static final long SIGN_OF_LIFE_SECONDS = 5;
	/** Le temps de préparer la fiche et de l'envoyer. */
	private static final long CARD_SECONDS = 90;
	/** Le temps, pour l'hôte, de se relier au jeu. */
	private static final long ENTRY_SECONDS = 30;
	/** C'est l'hôte qui mesure les délais ; l'ami n'attend de son côté qu'un peu plus, au cas où l'hôte ne dirait plus rien. */
	private static final long MARGIN_SECONDS = 30;

	/** Le temps laissé à l'ami pour lire la fiche. */
	static final long REVIEW_MILLIS = TimeUnit.MINUTES.toMillis(5);

	private Admission() {
	}

	// ---- Côté ami ----

	/**
	 * Se présente, attend l'accord de l'hôte, examine sa fiche et demande à entrer. Interrompre le fil annule tout.
	 *
	 * @param review voir {@link GuestGate#open}
	 */
	static void request(Link link, Identity identity, String name, Situation situation, Runnable waiting,
			Function<byte[], CompletableFuture<Boolean>> review) throws IOException {
		introduceMyself(link, identity, name, situation);
		// La lecture se fait à part : une connexion bloquée en lecture ne s'interrompt pas, une attente si.
		CompletableFuture<byte[]> card = new CompletableFuture<>();
		CompletableFuture<Void> entry = new CompletableFuture<>();
		Thread.ofPlatform().daemon().name("portcraft-reponse").start(() -> listen(link, waiting, card, entry));
		CompletableFuture<Boolean> choice = null;
		try {
			choice = review.apply(card.get(DECISION_SECONDS + CARD_SECONDS + MARGIN_SECONDS, TimeUnit.SECONDS));
			// L'hôte peut arrêter pendant la lecture : la fin de la liaison met alors aussi fin à l'attente.
			CompletableFuture.anyOf(choice, entry).get(REVIEW_MILLIS / 1000 + MARGIN_SECONDS, TimeUnit.SECONDS);
			// L'hôte a ouvert avant qu'on le lui demande.
			if (!choice.isDone()) throw refusal(WELCOME);
			if (!choice.get()) throw new CancellationException();
			say(link, ENTER);
			entry.get(ENTRY_SECONDS, TimeUnit.SECONDS);
		} catch (ExecutionException e) {
			if (e.getCause() instanceof CancellationException) throw declined(link);
			throw e.getCause() instanceof PortcraftException known ? known : new IOException("examen impossible", e.getCause());
		} catch (CancellationException e) {
			throw declined(link);
		} catch (TimeoutException e) {
			throw refusal(NO_ANSWER);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("demande annulée", e);
		} finally {
			if (choice != null) choice.cancel(false);
		}
	}

	private static void introduceMyself(Link link, Identity identity, String name, Situation situation) throws IOException {
		byte[] version = situation.gameVersion().getBytes(StandardCharsets.US_ASCII);
		byte[] loader = situation.loader().getBytes(StandardCharsets.US_ASCII);
		byte[] text = name.getBytes(StandardCharsets.US_ASCII);
		byte[] said = ByteBuffer.allocate(4 + 1 + version.length + 1 + loader.length + text.length).putInt(situation.protocol())
				.put((byte) version.length).put(version).put((byte) loader.length).put(loader).put(text).array();
		try {
			ByteBuffer introduction = ByteBuffer.allocate(HEADER + said.length);
			introduction.put(identity.publicKey()).put(identity.sign(statement(link, said))).put(said);
			link.sending().send(introduction.array(), 0, introduction.capacity());
		} catch (GeneralSecurityException e) {
			throw new IOException("signature impossible", e);
		}
	}

	/** Lit tout ce que dit l'hôte jusqu'à l'entrée en jeu, et rien au-delà. */
	private static void listen(Link link, Runnable waiting, CompletableFuture<byte[]> card, CompletableFuture<Void> entry) {
		try {
			byte word;
			while ((word = hear(link)) == WAIT) waiting.run();
			if (word != ACCEPTED) throw refusal(word);
			card.complete(Card.receive(link.receiving()));
			word = hear(link);
			if (word != WELCOME) throw refusal(word);
			entry.complete(null);
		} catch (IOException | RuntimeException e) {
			PortcraftException reason = e instanceof PortcraftException known ? known
					: new PortcraftException(PortcraftException.Reason.INVITE_EXPIRED, "liaison coupée", e);
			card.completeExceptionally(reason);
			entry.completeExceptionally(reason);
		}
	}

	private static byte hear(Link link) throws IOException {
		byte[] message = link.receiving().receive();
		if (message == null) throw new PortcraftException(PortcraftException.Reason.INVITE_EXPIRED, "partage arrêté");
		return message.length == 1 ? message[0] : 0;
	}

	/** L'hôte a dit autre chose que ce qui permettait de continuer. */
	private static PortcraftException refusal(byte word) {
		return new PortcraftException(switch (word) {
			case REFUSED -> PortcraftException.Reason.REFUSED;
			case BANNED -> PortcraftException.Reason.BANNED;
			case NO_ANSWER -> PortcraftException.Reason.NO_ANSWER;
			case TOO_SLOW -> PortcraftException.Reason.TOO_SLOW;
			default -> PortcraftException.Reason.OTHER_MOD_VERSION;
		}, "entrée refusée");
	}

	private static PortcraftException declined(Link link) {
		link.sending().socket().sendClose();
		return new PortcraftException(PortcraftException.Reason.DECLINED, "l'ami n'entre pas");
	}

	// ---- Côté hôte ----

	/** Vérifie l'identité annoncée. La signature couvre cette liaison précise : elle ne peut pas resservir ailleurs. */
	static Guest introduce(Link link) throws IOException {
		byte[] introduction = link.receiving().receive();
		if (introduction == null || introduction.length <= HEADER || introduction.length > MAX_INTRODUCTION) throw new IOException("présentation invalide");
		ByteBuffer in = ByteBuffer.wrap(introduction);
		byte[] key = bytes(in, Identity.PUBLIC_BYTES);
		byte[] proof = bytes(in, Identity.SIGNATURE_BYTES);
		byte[] said = bytes(in.slice(), in.remaining());
		if (!Identity.verify(key, statement(link, said), proof)) throw new IOException("identité non prouvée");
		try {
			int protocol = in.getInt();
			String version = text(in, in.get() & 0xFF);
			String loader = text(in, in.get() & 0xFF);
			return new Guest(Identity.idOf(key), text(in, in.remaining()), new Situation(protocol, version, loader));
		} catch (BufferUnderflowException | IllegalArgumentException e) {
			throw new IOException("présentation invalide", e);
		}
	}

	private static byte[] bytes(ByteBuffer in, int length) {
		byte[] bytes = new byte[length];
		in.get(bytes);
		return bytes;
	}

	private static String text(ByteBuffer in, int length) {
		return new String(bytes(in, length), StandardCharsets.US_ASCII);
	}

	/** Demande son avis à l'hôte. Renvoie vrai si l'ami est accepté ; sinon, la réponse lui a été transmise. */
	static boolean decide(Link link, Guest guest, Doorman doorman) throws IOException {
		CompletableFuture<Doorman.Answer> decision = doorman.ask(guest);
		try {
			if (!decision.isDone()) say(link, WAIT);
			return switch (await(link, decision, TimeUnit.SECONDS.toMillis(DECISION_SECONDS))) {
				case ACCEPT -> true;
				case REFUSE -> say(link, REFUSED);
				case BANNED -> say(link, BANNED);
			};
		} catch (TimeoutException e) {
			return say(link, NO_ANSWER);
		} catch (ExecutionException | CancellationException e) {
			return say(link, REFUSED);
		} finally {
			decision.cancel(false);
		}
	}

	/** Annonce à l'ami qu'il est accepté et lui envoie la fiche, déjà préparée par {@link Card#pack}. */
	static void show(Link link, byte[] card) throws IOException {
		say(link, ACCEPTED);
		Card.send(link.sending(), card);
	}

	/** Attend que l'ami ait lu la fiche. Renvoie vrai s'il veut entrer, faux s'il renonce ou tarde trop. */
	static boolean awaitEntry(Link link, long millis) throws IOException {
		CompletableFuture<Boolean> entry = new CompletableFuture<>();
		// S'il ne répond jamais, ce fil finit avec la liaison.
		Thread.ofPlatform().daemon().name("portcraft-examen").start(() -> {
			try {
				byte[] said = link.receiving().receive();
				entry.complete(said != null && said.length == 1 && said[0] == ENTER);
			} catch (IOException | RuntimeException e) {
				entry.complete(false);
			}
		});
		try {
			return await(link, entry, millis);
		} catch (TimeoutException e) {
			return say(link, TOO_SLOW);
		} catch (ExecutionException e) {
			throw new IOException(e.getCause());
		}
	}

	/** Attend en donnant signe de vie à l'ami : cela échoue s'il est parti, et le relais ne coupe pas une liaison muette. */
	private static <T> T await(Link link, CompletableFuture<T> answer, long millis) throws IOException, ExecutionException, TimeoutException {
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
		try {
			while (true) {
				long left = deadline - System.nanoTime();
				try {
					return answer.get(Math.min(left, TimeUnit.SECONDS.toNanos(SIGN_OF_LIFE_SECONDS)), TimeUnit.NANOSECONDS);
				} catch (TimeoutException e) {
					if (deadline - System.nanoTime() <= 0) throw e;
					link.sending().socket().ping();
					link.receiving().socket().ping();
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrompu", e);
		}
	}

	static void welcome(Link link) throws IOException {
		say(link, WELCOME);
	}

	static long introductionMillis() {
		return TimeUnit.SECONDS.toMillis(INTRODUCTION_SECONDS);
	}

	private static boolean say(Link link, byte word) throws IOException {
		link.sending().send(new byte[] {word}, 0, 1);
		return false;
	}

	/** Ce que l'ami signe : tout ce qu'il dit de lui, pour cette liaison et aucune autre. */
	private static byte[] statement(Link link, byte[] said) {
		// Même ordre des deux côtés : d'abord la liaison vers l'hôte, puis celle vers l'ami.
		boolean host = link.sending().purpose() == SecureLink.TO_GUEST;
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes("portcraft/guest".getBytes(StandardCharsets.US_ASCII));
		out.writeBytes((host ? link.receiving() : link.sending()).binding());
		out.writeBytes((host ? link.sending() : link.receiving()).binding());
		out.writeBytes(said);
		return out.toByteArray();
	}
}
