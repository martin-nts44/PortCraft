package portcraft.core;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.ToIntFunction;

/**
 * Porte d'entrée côté hôte. Elle n'écoute que sur ce PC et n'ouvre une connexion vers le monde
 * qu'une fois prouvé, sur les deux sens de la liaison, que le visiteur possède l'invitation.
 */
public final class HostGate implements Closeable {
	/** Toujours 127.0.0.1, même si Java préfère IPv6 : cloudflared et Minecraft utilisent cette adresse. */
	public static final InetAddress THIS_PC = thisPc();

	private static final int MAX_WAITING = 32;
	private static final int MAX_PLAYING = 64;
	/** Délai total pour prouver qu'on a l'invitation, quoi que le visiteur envoie entre-temps. */
	private static final int HANDSHAKE_TIMEOUT = 10_000;
	private static final long PAIRING_SECONDS = 20;
	/** Le jeu de l'ami se présente dès qu'il est accepté. Un serveur, lui, coupe de lui-même après 30 secondes de silence. */
	private static final long LOGIN_SECONDS = 20;
	/** La fiche se prépare dès le début du partage : au-delà, mieux vaut laisser entrer l'ami sans elle. */
	private static final long CARD_READY_SECONDS = 20;
	private static final long CARD_SENT_SECONDS = 60;
	private static final long REVIEW_MARGIN = 30_000;
	/** Demandes que l'hôte peut avoir devant lui en même temps ; au-delà, un visiteur doit réessayer plus tard. */
	private static final int MAX_UNDECIDED = 8;
	private static final long ACCEPT_PAUSE = 200;

	private final ServerSocket server;
	private final ToIntFunction<Guest> gamePort;
	private final boolean separate;
	private final byte[] secret;
	private final String path;
	private final Doorman doorman;
	private final CompletableFuture<byte[]> card;
	private final Offer offer;
	/** Raccourci par les tests. */
	volatile long reviewMillis = Admission.REVIEW_MILLIS;
	private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor(
			task -> Thread.ofPlatform().daemon().name("portcraft-delais").unstarted(task));
	private final Semaphore waiting = new Semaphore(MAX_WAITING);
	private final Semaphore playing = new Semaphore(MAX_PLAYING);
	private final Semaphore undecided = new Semaphore(MAX_UNDECIDED);
	/** Qui se trouve derrière chaque connexion au jeu, d'après son port. */
	private final Map<Integer, Guest> guests = new ConcurrentHashMap<>();
	private final Set<Visit> visits = ConcurrentHashMap.newKeySet();
	/** L'ami qui lit la fiche, d'après son identifiant : une seule visite chacun, sinon un seul ami prendrait toutes les places. */
	private final Map<String, Visit> readers = new ConcurrentHashMap<>();
	private final Set<Socket> open = ConcurrentHashMap.newKeySet();
	private final Map<ByteBuffer, Half> halves = new HashMap<>();

	/** Un sens déjà arrivé, qui attend l'autre. */
	private record Half(SecureLink link, Socket socket, CountDownLatch claimed) {
	}

	/** Un ami et sa liaison, depuis qu'il s'est présenté jusqu'à son départ. */
	private static final class Visit {
		final Guest guest;
		final Link link;
		/** Faux tant que l'ami n'est pas relié au jeu : il attend la réponse de l'hôte, ou lit sa fiche. */
		volatile boolean inside;

		Visit(Guest guest, Link link) {
			this.guest = guest;
			this.link = link;
		}
	}

	/**
	 * @param gamePort port de ce PC où relier cet ami. Demandé hors du fil du jeu, à chaque entrée : il peut dépendre de sa version
	 *        de Minecraft
	 * @param separate vrai si le jeu est un autre programme : la porte vérifie alors elle-même le pseudo de chaque ami
	 * @param card la fiche montrée à chaque ami accepté, préparée par {@link Card#pack}. Vide si sa préparation échoue
	 */
	HostGate(ToIntFunction<Guest> gamePort, boolean separate, byte[] secret, Doorman doorman, CompletableFuture<byte[]> card, Offer offer)
			throws IOException {
		this.gamePort = gamePort;
		this.separate = separate;
		this.secret = secret.clone();
		this.path = SecureLink.path(secret);
		this.doorman = doorman;
		this.card = card;
		this.offer = offer;
		this.server = new ServerSocket(0, 50, THIS_PC);
		Thread.ofPlatform().daemon().name("portcraft-porte").start(this::acceptLoop);
	}

	public int port() {
		return server.getLocalPort();
	}

	/** L'ami derrière une connexion au jeu, ou {@code null} si elle ne vient pas d'ici. */
	Guest guestAt(int localPort) {
		return guests.get(localPort);
	}

	/** Les amis reliés au jeu. Chacun une seule fois, même si une ancienne liaison finit de se fermer pendant qu'il revient. */
	List<Guest> friends() {
		Map<String, Guest> found = new LinkedHashMap<>();
		for (Visit visit : visits) if (visit.inside) found.putIfAbsent(visit.guest.id(), visit.guest);
		return List.copyOf(found.values());
	}

	/** Ce qu'un message attendrait derrière les autres, pour l'ami le moins bien servi. */
	long waitingMillis() {
		long most = 0;
		for (Visit visit : visits) if (visit.inside) most = Math.max(most, visit.link.sending().socket().waitingNanos());
		return most / 1_000_000;
	}

	/** L'aller-retour jusqu'à cet ami, tel que {@link #guestAt} ou {@link #friends} le donne. -1 si on ne le connaît pas encore. */
	int tripMillis(Guest guest) {
		// Le même objet, et non le même ami : une ancienne liaison peut finir de se fermer pendant qu'il revient.
		for (Visit visit : visits) if (visit.guest == guest) return visit.link.sending().socket().tripMillis();
		return -1;
	}

	/**
	 * Coupe aussitôt cet ami, même si le portier vient à peine de l'accepter. Il peut revenir : c'est au portier de le refuser,
	 * et il doit donc le savoir avant cet appel.
	 */
	void disconnect(String guestId) {
		for (Visit visit : visits) {
			// Le jeu voit la fin de la liaison et retire le joueur ; Relay ferme ensuite la connexion au jeu.
			if (visit.guest.id().equals(guestId) && visits.remove(visit)) visit.link.close();
		}
	}

	private static InetAddress thisPc() {
		try {
			return InetAddress.getByAddress("127.0.0.1", new byte[] {127, 0, 0, 1});
		} catch (UnknownHostException e) {
			throw new IllegalStateException(e);
		}
	}

	private void acceptLoop() {
		while (!server.isClosed()) {
			try {
				welcome(server.accept());
			} catch (IOException e) {
				pause();
			}
		}
	}

	private void welcome(Socket visitor) throws IOException {
		if (!waiting.tryAcquire()) {
			visitor.close();
			return;
		}
		boolean started = false;
		try {
			track(visitor);
			Thread.ofPlatform().daemon().name("portcraft-visiteur").start(() -> serve(visitor));
			started = true;
		} catch (OutOfMemoryError e) {
			pause(); // Le système refuse un fil de plus : ce visiteur attendra, le partage continue.
		} finally {
			if (!started) {
				waiting.release();
				release(visitor);
			}
		}
	}

	private static void pause() {
		try {
			Thread.sleep(ACCEPT_PAUSE);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private void serve(Socket visitor) {
		Half other = null;
		boolean handedOver = false;
		try {
			SecureLink link;
			try {
				link = identify(visitor);
				if (link == null) return;
				Half mine = new Half(link, visitor, new CountDownLatch(1));
				other = pair(mine);
				if (other == null) {
					handedOver = awaitOther(mine);
					return;
				}
			} finally {
				waiting.release();
			}
			if (other.link.purpose() != link.purpose()) play(link, other.link);
		} catch (IOException | RuntimeException ignored) {
			// Visiteur sans invitation, robot ou coupure : rien à signaler au joueur.
		} finally {
			if (!handedOver) release(visitor);
			if (other != null) release(other.socket);
		}
	}

	/** Renvoie la liaison d'un ami qui possède l'invitation, ou {@code null} s'il n'y a rien à relier. */
	private SecureLink identify(Socket visitor) throws IOException {
		visitor.setTcpNoDelay(true);
		Future<?> deadline;
		try {
			deadline = deadlines.schedule(() -> release(visitor), HANDSHAKE_TIMEOUT, TimeUnit.MILLISECONDS);
		} catch (RejectedExecutionException e) {
			throw new IOException("partage arrêté", e);
		}
		try {
			WebSocket socket = WebSocket.accept(visitor, path, offer);
			if (socket == null) return null;
			SecureLink link = SecureLink.accept(socket, secret);
			if (link.purpose() != SecureLink.PROBE) return link;
			socket.sendClose();
			return null;
		} finally {
			deadline.cancel(false);
		}
	}

	/** Le second sens arrivé récupère le premier et prend la partie en charge. */
	private Half pair(Half mine) {
		ByteBuffer session = ByteBuffer.wrap(mine.link.session());
		synchronized (halves) {
			Half other = halves.remove(session);
			if (other == null) halves.put(session, mine);
			else other.claimed.countDown();
			return other;
		}
	}

	private boolean awaitOther(Half mine) {
		try {
			if (mine.claimed.await(PAIRING_SECONDS, TimeUnit.SECONDS)) return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		synchronized (halves) {
			return !halves.remove(ByteBuffer.wrap(mine.link.session()), mine);
		}
	}

	private void play(SecureLink one, SecureLink two) throws IOException {
		if (!playing.tryAcquire()) return;
		Link link = one.purpose() == SecureLink.TO_GUEST ? new Link(one, two) : new Link(two, one);
		Socket game = new Socket();
		int port = 0;
		Visit visit = null;
		try {
			Guest guest = introduce(link);
			visit = new Visit(guest, link);
			// Avant de consulter le portier : ainsi, un bannissement décidé pendant sa réponse coupe aussi cette liaison.
			visits.add(visit);
			if (server.isClosed() || !admit(link, guest) || !examined(visit) || !visits.contains(visit)) return;
			track(game);
			game.connect(new InetSocketAddress(THIS_PC, gamePort.applyAsInt(guest)), HANDSHAKE_TIMEOUT);
			port = game.getLocalPort();
			guests.put(port, guest);
			Admission.welcome(link);
			if (separate && !sameName(game, link, guest)) return;
			visit.inside = true;
			Relay.run(game, link);
		} finally {
			if (visit != null) visits.remove(visit);
			guests.remove(port);
			release(game);
			playing.release();
		}
	}

	/**
	 * Un serveur séparé ne sait pas qui l'hôte a accepté : son jeu doit s'y présenter sous le pseudo annoncé. Transmet ensuite au
	 * serveur ce qui a été lu, tel quel. Dans un monde solo, c'est le jeu de l'hôte qui fait ce contrôle.
	 */
	private boolean sameName(Socket game, Link link, Guest guest) throws IOException {
		ByteArrayOutputStream received = new ByteArrayOutputStream();
		Greeting greeting = null;
		Future<?> deadline = deadlines.schedule(link::close, LOGIN_SECONDS, TimeUnit.SECONDS);
		try {
			while (greeting == null) {
				byte[] data = link.receiving().receive();
				if (data == null) return false;
				received.writeBytes(data);
				greeting = Greeting.read(received.toByteArray());
			}
		} finally {
			deadline.cancel(false);
		}
		if (greeting.name() == null || greeting.name().equals(guest.name())) {
			received.writeTo(game.getOutputStream());
			return true;
		}
		byte[] reason = Greeting.wrongName();
		link.sending().send(reason, 0, reason.length);
		link.sending().sendEnd();
		leave(link);
		return false;
	}

	/** Laisse à l'ami le temps de lire la réponse. */
	private static void leave(Link link) {
		link.sending().socket().sendClose();
		pause();
	}

	private Guest introduce(Link link) throws IOException {
		Future<?> deadline = deadlines.schedule(link::close, Admission.introductionMillis(), TimeUnit.MILLISECONDS);
		try {
			return Admission.introduce(link);
		} finally {
			deadline.cancel(false);
		}
	}

	/** Vrai si l'hôte veut bien de cet ami. */
	private boolean admit(Link link, Guest guest) throws IOException {
		if (!undecided.tryAcquire()) return false;
		try {
			if (Admission.decide(link, guest, doorman)) return true;
			leave(link);
			return false;
		} finally {
			undecided.release();
		}
	}

	/** Montre la fiche à l'ami et attend qu'il veuille toujours entrer. Rien n'est encore ouvert vers le jeu. */
	private boolean examined(Visit visit) throws IOException {
		Link link = visit.link;
		Visit previous = readers.put(visit.guest.id(), visit);
		if (previous != null) previous.link.close();
		try {
			byte[] packed = packedCard();
			Future<?> deadline = deadlines.schedule(link::close, CARD_SENT_SECONDS, TimeUnit.SECONDS);
			try {
				Admission.show(link, packed);
			} finally {
				deadline.cancel(false);
			}
			// L'attente a sa propre limite ; celle-ci couvre le cas où un envoi resterait bloqué.
			deadline = deadlines.schedule(link::close, reviewMillis + REVIEW_MARGIN, TimeUnit.MILLISECONDS);
			try {
				if (Admission.awaitEntry(link, reviewMillis)) return true;
			} finally {
				deadline.cancel(false);
			}
			// Remplacée par une visite plus récente, celle-ci rend sa place tout de suite.
			if (readers.get(visit.guest.id()) == visit) leave(link);
			return false;
		} finally {
			readers.remove(visit.guest.id(), visit);
		}
	}

	private byte[] packedCard() throws IOException {
		try {
			return card.get(CARD_READY_SECONDS, TimeUnit.SECONDS);
		} catch (ExecutionException | TimeoutException e) {
			return Card.pack(new byte[0]);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrompu", e);
		}
	}

	/** Retient chaque connexion, pour pouvoir toutes les couper à l'arrêt du partage. */
	private void track(Socket socket) throws IOException {
		open.add(socket);
		if (server.isClosed()) {
			release(socket);
			throw new IOException("partage arrêté");
		}
	}

	private void release(Socket socket) {
		open.remove(socket);
		try {
			socket.close();
		} catch (IOException ignored) {
			// Déjà fermé.
		}
	}

	/**
	 * N'accepte plus personne et coupe tout le monde, sauf ceux-ci : le jeu est en train de les renvoyer, et ils gardent leur liaison
	 * le temps de lire pourquoi. {@link #close()} reste à appeler ensuite.
	 */
	void closeExcept(Set<String> leaving) {
		closeDoor();
		for (Visit visit : visits) {
			if ((!visit.inside || !leaving.contains(visit.guest.id())) && visits.remove(visit)) visit.link.close();
		}
	}

	/** Attend que chacun soit parti de lui-même, au plus ce temps-là. */
	void awaitEmpty(long millis) {
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
		while (!visits.isEmpty() && System.nanoTime() < deadline && !Thread.currentThread().isInterrupted()) pause();
	}

	private void closeDoor() {
		try {
			server.close();
		} catch (IOException ignored) {
			// Déjà fermé.
		}
	}

	@Override
	public void close() {
		closeDoor();
		deadlines.shutdownNow();
		for (Socket socket : open) release(socket);
	}
}
