package portcraft.core;

import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Fait circuler les octets entre une connexion locale à Minecraft et la liaison chiffrée.
 *
 * <p>Volontairement sans fils virtuels, ici comme dans le reste du paquet : sous Windows, une connexion
 * utilisée en même temps dans les deux sens par des fils virtuels finit par se figer (constaté en Java 25).
 */
final class Relay {
	private static final int BUFFER = 16 * 1024;
	private static final long PING_SECONDS = 25;
	private static final long SILENCE_SECONDS = 90;
	private static final long DRAIN_SECONDS = 5;
	private static final long GOODBYE_SECONDS = 2;

	private Relay() {
	}

	/** Bloque jusqu'à la fin de la partie, puis ferme les deux côtés. */
	static void run(Socket game, Link link) {
		CountDownLatch ending = new CountDownLatch(1);
		CountDownLatch bothWays = new CountDownLatch(2);
		CountDownLatch peerLeft = new CountDownLatch(1);
		WebSocket sending = link.sending().socket();
		WebSocket receiving = link.receiving().socket();
		try (game; link) {
			game.setTcpNoDelay(true);
			start("portcraft-envoi", () -> upload(game, link.sending()), ending, bothWays);
			start("portcraft-reception", () -> download(game, link.receiving()), ending, bothWays);
			// Rien d'utile n'arrive par ici : seulement la fermeture et les réponses aux signes de vie.
			start("portcraft-ecoute", () -> { while (sending.receive() != null) { } }, ending, peerLeft);

			// Dès l'entrée : les ms de cet ami sont ainsi connues avant même qu'il apparaisse dans le monde.
			sending.measure();
			for (long second = 1; !ending.await(1, TimeUnit.SECONDS); second++) {
				long silence = Math.max(receiving.nanosSinceLastReceived(), sending.nanosSinceLastReceived());
				if (silence > TimeUnit.SECONDS.toNanos(SILENCE_SECONDS)) return;
				if (second % PING_SECONDS == 0) {
					receiving.ping();
					sending.ping();
				}
				sending.measure();
			}
			// Laisse arriver les derniers messages, par exemple la raison d'une expulsion.
			if (bothWays.await(DRAIN_SECONDS, TimeUnit.SECONDS)) {
				sending.sendClose();
				receiving.sendClose();
				peerLeft.await(GOODBYE_SECONDS, TimeUnit.SECONDS);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (IOException ignored) {
			// Une liaison coupée se voit déjà en jeu.
		}
	}

	private static void upload(Socket game, SecureLink link) throws IOException {
		byte[] buffer = new byte[BUFFER];
		boolean open = true;
		int read;
		while ((read = game.getInputStream().read(buffer)) >= 0) {
			if (!open) continue; // Vider la connexion évite qu'elle soit coupée avant la fin de l'autre sens.
			try {
				link.send(buffer, 0, read);
			} catch (IOException e) {
				open = false;
			}
		}
		if (open) link.sendEnd();
	}

	private static void download(Socket game, SecureLink link) throws IOException {
		try {
			byte[] data;
			while ((data = link.receive()) != null) game.getOutputStream().write(data);
		} finally {
			game.shutdownOutput();
		}
	}

	private interface Pump {
		void run() throws IOException;
	}

	private static void start(String name, Pump pump, CountDownLatch... done) {
		Thread.ofPlatform().daemon().name(name).start(() -> {
			try {
				pump.run();
			} catch (IOException ignored) {
				// Fin de liaison, propre ou non : même suite.
			} finally {
				for (CountDownLatch latch : done) latch.countDown();
			}
		});
	}
}
