package portcraft.core;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Un partage de monde ou de serveur, du clic sur « Inviter » jusqu'à l'arrêt. L'interface lit {@link #phase()} quand elle veut. */
public final class HostSession {
	public enum Phase { DOWNLOADING, STARTING, CHECKING, READY, FAILED, STOPPED }

	private static final Duration TUNNEL_TIMEOUT = Duration.ofSeconds(60);
	/** Un nouveau tunnel est joignable en 5 à 120 secondes selon les jours (mesuré), sans que Cloudflare le garantisse. */
	private static final Duration CHECK_TIMEOUT = Duration.ofMinutes(5);
	/** Les amis qui ont le mod n'en ont pas besoin, mais le lien ne s'ouvre dans un navigateur qu'une fois son nom publié. */
	private static final Duration PUBLICATION_TIMEOUT = Duration.ofSeconds(30);

	private static final long CHECK_PAUSE = 2_000;
	private static final int GAME_TIMEOUT = 2_000;
	private static final long GOODBYE = 3_000;

	private final Path directory;
	private final int gamePort;
	private final boolean separate;
	private final int protocol;
	private final String gameVersion;
	private final CompletableFuture<byte[]> card;
	private final Doorman doorman;
	private final String world;
	private final Offer offer;
	private final byte[] secret = Invite.newSecret();

	private volatile Phase phase = Phase.DOWNLOADING;
	private volatile double progress;
	private volatile PortcraftException failure;
	private volatile Invite invite;
	private Thread worker;
	private Thread cardWorker;
	private HostGate gate;
	private Cloudflared tunnel;

	private HostSession(Path directory, int gamePort, boolean separate, int protocol, String gameVersion, String world, Supplier<byte[]> card,
			Doorman doorman, Offer offer) {
		this.directory = directory;
		this.gamePort = gamePort;
		this.separate = separate;
		this.protocol = protocol;
		this.gameVersion = gameVersion;
		// Pendant que le tunnel s'ouvre : la fiche est prête bien avant le premier ami.
		this.card = CompletableFuture.supplyAsync(() -> Card.pack(card.get()), task -> {
			cardWorker = Thread.ofPlatform().daemon().name("portcraft-fiche").unstarted(task);
			cardWorker.start();
		});
		this.doorman = doorman;
		this.world = world;
		this.offer = offer;
	}

	/**
	 * Démarre en arrière-plan ; le jeu continue de tourner pendant ce temps.
	 *
	 * @param separate vrai si ce port est celui d'un autre programme : on vérifie d'abord qu'il répond, puis le pseudo de chaque ami
	 * @param world identifiant du monde, voir {@link Invite#world()}
	 * @param card ce que chaque ami accepté reçoit avant d'entrer, 2 Mo au plus. Demandé une seule fois, hors du fil du jeu. En cas
	 *        d'échec, les amis reçoivent une fiche vide
	 * @param doorman décide qui entre
	 * @param offer ce que montre la page d'invitation
	 */
	public static HostSession start(Path directory, int gamePort, boolean separate, int protocol, String gameVersion, String world,
			Supplier<byte[]> card, Doorman doorman, Offer offer) {
		HostSession session = new HostSession(directory, gamePort, separate, protocol, gameVersion, world, card, doorman, offer);
		session.worker = Thread.ofPlatform().daemon().name("portcraft-partage").unstarted(session::run);
		session.worker.start();
		return session;
	}

	/** À appeler au démarrage du jeu : arrête le tunnel d'une partie précédente qui aurait planté. */
	public static void cleanUp(Path directory) {
		Thread.ofPlatform().daemon().name("portcraft-menage").start(() -> {
			try {
				Cloudflared.stopLeftovers(directory);
			} catch (IOException | RuntimeException ignored) {
				// Sera retenté au prochain partage.
			}
		});
	}

	private void run() {
		try {
			if (separate) reachGame();
			Path program = Cloudflared.install(directory, value -> progress = value);
			Cloudflared started = open(program);
			if (started == null) return;
			String name = started.awaitTunnel(TUNNEL_TIMEOUT);
			Invite candidate = new Invite(name, secret, protocol, gameVersion, world);
			if (!advance(Phase.CHECKING)) return;
			check(candidate);
			synchronized (this) {
				if (advance(Phase.READY)) invite = candidate;
			}
		} catch (PortcraftException e) {
			fail(e);
		} catch (IOException | RuntimeException | LinkageError e) {
			fail(new PortcraftException(PortcraftException.Reason.TUNNEL_FAILED, e.toString(), e));
		}
	}

	/** Un serveur réglé pour écouter à une autre adresse serait injoignable : autant le dire avant d'ouvrir un tunnel. */
	private void reachGame() throws PortcraftException {
		try (Socket game = new Socket()) {
			game.connect(new InetSocketAddress(HostGate.THIS_PC, gamePort), GAME_TIMEOUT);
		} catch (IOException e) {
			throw new PortcraftException(PortcraftException.Reason.GAME_UNREACHABLE, "le serveur ne répond pas sur ce PC", e);
		}
	}

	/** Lance le tunnel sans tenir le verrou : {@link #stop()} est appelé par le jeu et ne doit jamais attendre. */
	private Cloudflared open(Path program) throws IOException {
		// Le même port pour tous : le jeu explique lui-même à un ami que sa version ne convient pas. Un traducteur de versions
		// prendrait place ici, d'après Guest#situation.
		HostGate door = new HostGate(guest -> gamePort, separate, secret, doorman, card, offer);
		synchronized (this) {
			if (!advance(Phase.STARTING)) {
				door.close();
				return null;
			}
			gate = door;
		}
		Cloudflared started = Cloudflared.start(program, directory, door.port());
		synchronized (this) {
			if (phase != Phase.STARTING) {
				started.stop();
				return null;
			}
			tunnel = started;
		}
		started.onExit().thenRun(this::tunnelExited);
		return started;
	}

	/** Pendant le démarrage, {@link Cloudflared#awaitTunnel} échoue de lui-même, avec une raison plus précise. */
	private synchronized void tunnelExited() {
		if (phase == Phase.STARTING) return;
		fail(new PortcraftException(PortcraftException.Reason.TUNNEL_LOST, "cloudflared s'est arrêté"));
	}

	/** Emprunte tout le chemin qu'un ami empruntera. Le code n'est montré que s'il fonctionne vraiment. */
	private void check(Invite candidate) throws IOException {
		long deadline = System.nanoTime() + CHECK_TIMEOUT.toNanos();
		IOException last = null;
		while (phase == Phase.CHECKING && System.nanoTime() < deadline) {
			pause();
			try {
				Dialer.probe(candidate);
				awaitPublication(candidate);
				return;
			} catch (IOException e) {
				last = e;
			}
		}
		if (phase == Phase.CHECKING) {
			throw new PortcraftException(PortcraftException.Reason.TUNNEL_FAILED, "le tunnel ne répond pas", last);
		}
	}

	private void awaitPublication(Invite candidate) throws IOException {
		long deadline = System.nanoTime() + PUBLICATION_TIMEOUT.toNanos();
		while (phase == Phase.CHECKING && System.nanoTime() < deadline && !Dialer.published(candidate.host())) pause();
	}

	private static void pause() throws IOException {
		try {
			Thread.sleep(CHECK_PAUSE);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrompu", e);
		}
	}

	private synchronized boolean advance(Phase next) {
		if (phase == Phase.STOPPED || phase == Phase.FAILED) return false;
		phase = next;
		return true;
	}

	private synchronized void fail(PortcraftException reason) {
		if (phase == Phase.STOPPED || phase == Phase.FAILED) return;
		failure = reason;
		phase = Phase.FAILED;
		release();
	}

	/** Arrête le partage : le code cesse aussitôt de fonctionner et les amis sont déconnectés. */
	public synchronized void stop() {
		if (phase == Phase.STOPPED) return;
		phase = Phase.STOPPED;
		release();
	}

	/**
	 * Comme {@link #stop()}, mais ces amis gardent leur liaison un court instant : le jeu les renvoie en leur disant pourquoi.
	 * Personne ne peut plus entrer entre-temps. N'attend jamais.
	 */
	public synchronized void stop(Set<String> leaving) {
		if (phase != Phase.READY || leaving.isEmpty()) {
			stop();
			return;
		}
		phase = Phase.STOPPED;
		invite = null;
		gate.closeExcept(leaving);
		Thread.ofPlatform().daemon().name("portcraft-adieu").start(() -> {
			gate.awaitEmpty(GOODBYE);
			synchronized (this) {
				release();
			}
		});
	}

	private void release() {
		invite = null;
		if (Thread.currentThread() != worker) worker.interrupt();
		cardWorker.interrupt();
		if (gate != null) gate.close();
		if (tunnel != null) tunnel.stop();
	}

	/** L'ami derrière une connexion au jeu, d'après le port vu par le serveur. {@code null} si elle ne vient pas d'ici. */
	public synchronized Guest guestAt(int port) {
		return gate == null ? null : gate.guestAt(port);
	}

	/** Le retard de la liaison vers les amis : voir {@link HostGate#waitingMillis}. */
	public synchronized long waitingMillis() {
		return gate == null ? 0 : gate.waitingMillis();
	}

	/** L'aller-retour jusqu'à cet ami : voir {@link HostGate#tripMillis}. */
	public synchronized int tripMillis(Guest guest) {
		return gate == null ? -1 : gate.tripMillis(guest);
	}

	/** Les amis reliés en ce moment. */
	public synchronized List<Guest> friends() {
		return gate == null ? List.of() : gate.friends();
	}

	/**
	 * Coupe la liaison d'un ami, sans rien demander au serveur. N'attend jamais. Pour l'empêcher de revenir, le portier doit
	 * déjà le refuser au moment de cet appel.
	 */
	public synchronized void disconnect(String guestId) {
		if (gate != null) gate.disconnect(guestId);
	}

	public Phase phase() {
		return phase;
	}

	/** Avancement du téléchargement, de 0 à 1. */
	public double progress() {
		return progress;
	}

	/** Présente seulement en phase {@link Phase#READY}. */
	public Invite invite() {
		return invite;
	}

	public PortcraftException failure() {
		return failure;
	}
}
