package portcraft.core;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * L'aller-retour entre ce PC et un serveur : le temps d'y ouvrir une connexion, refermée aussitôt sans rien y envoyer.
 * Rien n'est mesuré tant que personne ne le demande.
 */
public final class EdgePing {
	/** L'entrée des tunnels de Cloudflare : pendant un partage, le serveur même où passe le tunnel, sinon le plus proche. */
	public static final EdgePing CLOUDFLARE = new EdgePing("region1.v2.argotunnel.com", 7844);

	private static final int TIMEOUT = 3_000;
	/** Une connexion retardée par hasard ne doit pas se voir. */
	private static final int KEPT = 3;

	private final String host;
	private final int port;
	/** Le serveur à mesurer à la place de {@link #host}, ou {@code null}. */
	private final AtomicReference<InetAddress> chosen = new AtomicReference<>();
	private final AtomicBoolean measuring = new AtomicBoolean();
	/** Ne sert qu'au fil qui mesure : il n'y en a qu'un à la fois. */
	private final Deque<Integer> trips = new ArrayDeque<>();
	private volatile long measuredAt;
	private volatile boolean measured;
	private volatile int millis = -1;

	EdgePing(String host, int port) {
		this.host = host;
		this.port = port;
	}

	/** La dernière mesure, ou -1 si ce serveur ne répond pas ou si rien n'est encore mesuré. */
	public int millis() {
		return millis;
	}

	/** Mesure à nouveau si la dernière fois date de plus que cela. N'attend jamais : le résultat se lit ensuite dans {@link #millis}. */
	public void refresh(long maxAgeMillis) {
		if (measured && System.nanoTime() - measuredAt < maxAgeMillis * 1_000_000) return;
		if (!measuring.compareAndSet(false, true)) return;
		Thread.ofPlatform().daemon().name("portcraft-ms").start(() -> {
			try {
				measure();
			} finally {
				measuredAt = System.nanoTime();
				measured = true;
				measuring.set(false);
			}
		});
	}

	void measure() {
		try {
			InetAddress through = chosen.get();
			// Chercher l'adresse ne fait pas partie du trajet.
			InetSocketAddress server = new InetSocketAddress(through != null ? through : InetAddress.getByName(host), port);
			try (Socket socket = new Socket()) {
				long since = System.nanoTime();
				socket.connect(server, TIMEOUT);
				trips.addLast((int) Math.max(1, Math.round((System.nanoTime() - since) / 1e6)));
			}
			if (trips.size() > KEPT) trips.removeFirst();
			millis = trips.stream().sorted().toList().get((trips.size() - 1) / 2);
		} catch (IOException | RuntimeException unreachable) {
			trips.clear();
			millis = -1;
		}
	}

	/** Le tunnel passe par ce serveur. */
	void through(InetAddress server) {
		chosen.set(server);
	}

	/** Le tunnel qui passait par ce serveur est fini. Sans effet si un autre a pris sa place entre-temps. */
	void leave(InetAddress server) {
		chosen.compareAndSet(server, null);
	}
}
