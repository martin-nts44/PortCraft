package portcraft.core;

import java.io.Closeable;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Côté ami : un port sur son propre PC, auquel Minecraft se connecte comme à un serveur normal.
 * Se ferme tout seul une fois la partie terminée.
 */
public final class GuestGate implements Closeable {
	private static final int IDLE_CLOSE = 60_000;

	private final Invite invite;
	private final Identity identity;
	private final String name;
	private final Situation situation;
	private final ServerSocket server;
	private final AtomicReference<Link> ready;
	private final AtomicInteger active = new AtomicInteger();
	/** La liaison de la partie en cours, ou {@code null}. */
	private volatile Link playing;

	private GuestGate(Invite invite, Identity identity, String name, Situation situation, Link first) throws IOException {
		this.invite = invite;
		this.identity = identity;
		this.name = name;
		this.situation = situation;
		this.ready = new AtomicReference<>(first);
		this.server = new ServerSocket(0, 5, HostGate.THIS_PC);
		this.server.setSoTimeout(IDLE_CLOSE);
		Thread.ofPlatform().daemon().name("portcraft-ami").start(this::acceptLoop);
	}

	/**
	 * Rejoint l'hôte et obtient son accord avant même d'ouvrir l'écran de connexion, pour pouvoir expliquer un échec.
	 * Interrompre le fil annule la demande.
	 *
	 * @param waiting appelé, depuis un autre fil, si l'hôte doit donner son accord
	 * @param review reçoit la fiche de l'hôte une fois l'ami accepté, hors du fil du jeu. La réponse peut venir plus tard : vrai pour
	 *        entrer, faux ou une annulation pour renoncer, ce qui donne {@link PortcraftException.Reason#DECLINED}. Si l'hôte
	 *        arrête ou si la demande est interrompue pendant la lecture, c'est cette réponse attendue qui est annulée.
	 */
	public static GuestGate open(Invite invite, Identity identity, String name, Situation situation, Runnable waiting,
			Function<byte[], CompletableFuture<Boolean>> review) throws IOException {
		Link first = enter(invite, identity, name, situation, waiting, review);
		try {
			return new GuestGate(invite, identity, name, situation, first);
		} catch (IOException e) {
			first.close();
			throw e;
		}
	}

	private static Link enter(Invite invite, Identity identity, String name, Situation situation, Runnable waiting,
			Function<byte[], CompletableFuture<Boolean>> review) throws IOException {
		Link link = Dialer.openLink(invite);
		try {
			Admission.request(link, identity, name, situation, waiting, review);
			return link;
		} catch (IOException | RuntimeException e) {
			link.close();
			throw e;
		}
	}

	public int port() {
		return server.getLocalPort();
	}

	private void acceptLoop() {
		try {
			while (true) {
				try {
					Socket game = server.accept();
					active.incrementAndGet();
					Thread.ofPlatform().daemon().name("portcraft-partie").start(() -> serve(game));
				} catch (SocketTimeoutException e) {
					if (active.get() == 0) return;
				}
			}
		} catch (IOException ignored) {
			// Fermé par close().
		} finally {
			close();
		}
	}

	/** L'aller-retour jusqu'à l'hôte, ou -1 si on ne le connaît pas encore. */
	public int tripMillis() {
		Link link = playing;
		return link == null ? -1 : link.sending().socket().tripMillis();
	}

	private void serve(Socket game) {
		Link link = null;
		try (game) {
			link = ready.getAndSet(null);
			// Le jeu se reconnecte de lui-même : l'ami a déjà examiné la fiche en entrant.
			if (link == null) link = enter(invite, identity, name, situation, () -> { }, card -> CompletableFuture.completedFuture(true));
			playing = link;
			Relay.run(game, link);
		} catch (IOException ignored) {
			// Minecraft affiche lui-même la perte de connexion.
		} finally {
			if (playing == link) playing = null;
			active.decrementAndGet();
		}
	}

	@Override
	public void close() {
		try {
			server.close();
		} catch (IOException ignored) {
			// Déjà fermé.
		}
		Link unused = ready.getAndSet(null);
		if (unused != null) unused.close();
	}
}
