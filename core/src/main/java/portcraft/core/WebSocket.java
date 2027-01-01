package portcraft.core;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/** WebSocket (RFC 6455) réduit au nécessaire : des messages binaires sur une connexion bloquante. */
public final class WebSocket implements Closeable {
	/** Tant que le correspondant n'a pas prouvé qu'il a l'invitation, rien de plus long n'est accepté. */
	private static final int MAX_BEFORE_PROOF = 256;
	private static final int MAX_MESSAGE = 64 * 1024;
	private static final int MAX_CONTROL = 125;
	private static final int MAX_FRAGMENTS = 64;

	private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
	private static final int MAX_HEADERS = 16 * 1024;

	private static final int CONTINUATION = 0x0;
	private static final int BINARY = 0x2;
	private static final int CLOSE = 0x8;
	private static final int PING = 0x9;
	private static final int PONG = 0xA;

	private final Socket socket;
	private final InputStream in;
	private final OutputStream out;
	private final boolean client;
	/** Équitable : un signe de vie ne doit pas attendre la fin d'un gros envoi. */
	private final ReentrantLock writeLock = new ReentrantLock(true);
	private boolean closeSent;
	private volatile int maxMessage = MAX_BEFORE_PROOF;
	private volatile long lastReceived = System.nanoTime();
	/** Depuis quand on attend la réponse à la dernière mesure, ou 0. */
	private volatile long measuredSince;
	private volatile boolean measureSent;
	private volatile long lastTrip;
	private volatile long quickestTrip = Long.MAX_VALUE;

	private WebSocket(Socket socket, InputStream in, boolean client) throws IOException {
		this.socket = socket;
		this.in = in;
		this.out = socket.getOutputStream();
		this.client = client;
	}

	/** Ouvre la session côté ami, sur une connexion TLS déjà établie. */
	static WebSocket connect(Socket socket, String host, String path) throws IOException {
		byte[] nonce = new byte[16];
		new SecureRandom().nextBytes(nonce);
		String key = Base64.getEncoder().encodeToString(nonce);
		String request = "GET " + path + " HTTP/1.1\r\n"
				+ "Host: " + host + "\r\n"
				+ "Upgrade: websocket\r\n"
				+ "Connection: Upgrade\r\n"
				+ "Sec-WebSocket-Key: " + key + "\r\n"
				+ "Sec-WebSocket-Version: 13\r\n\r\n";
		socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
		socket.getOutputStream().flush();

		InputStream in = new BufferedInputStream(socket.getInputStream(), 32 * 1024);
		Head head = Head.read(in);
		String[] status = head.first.split(" ", 3);
		int code = status.length > 1 && status[1].matches("\\d{3}") ? Integer.parseInt(status[1]) : 0;
		if (code != 101) {
			// 530 : plus aucun tunnel ne porte ce nom. 404 : l'hôte ne reconnaît pas l'invitation.
			PortcraftException.Reason reason = code == 530 || code == 404
					? PortcraftException.Reason.INVITE_EXPIRED : PortcraftException.Reason.NETWORK;
			throw new PortcraftException(reason, "réponse HTTP " + code + " du relais");
		}
		if (!answerTo(key).equals(head.accept)) {
			throw new IOException("réponse WebSocket invalide");
		}
		return new WebSocket(socket, in, true);
	}

	/**
	 * Accepte la session côté hôte. Renvoie {@code null} si la requête n'est pas pour nous.
	 * Le relais joint l'IP du visiteur dans un en-tête : {@link Head} l'écarte sans la garder.
	 */
	static WebSocket accept(Socket socket, String path, Offer offer) throws IOException {
		InputStream in = new BufferedInputStream(socket.getInputStream(), 32 * 1024);
		Head head = Head.read(in);
		if (InvitePage.serve(head.first, socket.getOutputStream(), offer)) return null;
		boolean valid = head.first.startsWith("GET " + path + " ") && head.key != null
				&& "websocket".equalsIgnoreCase(head.upgrade);
		String response = valid
				? "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
						+ "Sec-WebSocket-Accept: " + answerTo(head.key) + "\r\n\r\n"
				: "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
		socket.getOutputStream().write(response.getBytes(StandardCharsets.US_ASCII));
		socket.getOutputStream().flush();
		return valid ? new WebSocket(socket, in, false) : null;
	}

	/** Le correspondant a prouvé qu'il possède l'invitation. */
	void trust() {
		maxMessage = MAX_MESSAGE;
	}

	public void send(byte[] data, int offset, int length) throws IOException {
		write(BINARY, data, offset, length);
	}

	/** Prochain message binaire, ou {@code null} quand le correspondant a fini proprement. */
	public byte[] receive() throws IOException {
		byte[] message = null;
		int fragments = 0;
		while (true) {
			int first = in.read();
			if (first < 0) return null;
			boolean last = (first & 0x80) != 0;
			int opcode = first & 0x0F;
			if ((first & 0x70) != 0) throw new IOException("extension WebSocket inattendue");

			int second = readByte();
			boolean masked = (second & 0x80) != 0;
			if (masked == client) throw new IOException("masque WebSocket incorrect");
			long length = second & 0x7F;
			if (length == 126) length = readNumber(2);
			else if (length == 127) length = readNumber(8);
			boolean control = opcode >= CLOSE;
			int limit = control ? MAX_CONTROL : maxMessage - (message == null ? 0 : message.length);
			if (length < 0 || length > limit || (control && !last)) throw new IOException("message trop long");

			byte[] mask = masked ? readFully(4) : null;
			byte[] payload = readFully((int) length);
			if (masked) applyMask(payload, 0, payload.length, mask);
			lastReceived = System.nanoTime();

			switch (opcode) {
				case BINARY, CONTINUATION -> {
					if ((opcode == CONTINUATION) != (message != null)) throw new IOException("fragment inattendu");
					if (++fragments > MAX_FRAGMENTS) throw new IOException("trop de fragments");
					message = message == null ? payload : concat(message, payload);
					if (last) return message;
				}
				case PING -> write(PONG, payload, 0, payload.length);
				case PONG -> answered(payload);
				case CLOSE -> {
					sendClose();
					return null;
				}
				default -> throw new IOException("type de message inattendu");
			}
		}
	}

	/** Signe de vie. Abandonne si une écriture est bloquée : l'absence de réponse se verra au contrôle suivant. */
	public void ping() throws IOException, InterruptedException {
		if (!writeLock.tryLock(2, TimeUnit.SECONDS)) return;
		try {
			write(PING, new byte[0], 0, 0);
		} finally {
			writeLock.unlock();
		}
	}

	/**
	 * Un signe de vie dont la réponse mesure le retard : voir {@link #waitingNanos}. N'en envoie pas d'autre tant qu'elle est en route ; ne
	 * remplace donc pas {@link #ping}, dont chaque envoi peut échouer et dire ainsi que l'autre est parti.
	 */
	public void measure() throws IOException, InterruptedException {
		if (measureSent) return;
		// Attendre son tour derrière un gros envoi fait partie du retard. Impair, pour ne jamais valoir 0.
		if (measuredSince == 0) measuredSince = System.nanoTime() | 1;
		if (!writeLock.tryLock(2, TimeUnit.SECONDS)) return;
		try {
			measureSent = true;
			byte[] mark = ByteBuffer.allocate(Long.BYTES).putLong(measuredSince).array();
			write(PING, mark, 0, mark.length);
		} finally {
			writeLock.unlock();
		}
	}

	/** L'autre côté renvoie ce qu'il a reçu. */
	private void answered(byte[] mark) {
		if (!measureSent || mark.length != Long.BYTES || ByteBuffer.wrap(mark).getLong() != measuredSince) return;
		lastTrip = System.nanoTime() - measuredSince;
		// Remonte d'un rien à chaque mesure : le trajet peut s'allonger en cours de partie.
		long usual = quickestTrip == Long.MAX_VALUE ? Long.MAX_VALUE : quickestTrip + quickestTrip / 64;
		quickestTrip = Math.min(lastTrip, usual);
		measuredSince = 0;
		measureSent = false;
	}

	/** Ce qu'un message envoyé maintenant attendrait derrière les autres, trajet non compris. */
	public long waitingNanos() {
		long quickest = quickestTrip, since = measuredSince;
		if (quickest == Long.MAX_VALUE) return 0;
		return Math.max(0, Math.max(lastTrip, since == 0 ? 0 : System.nanoTime() - since) - quickest);
	}

	/** L'aller-retour jusqu'à l'autre joueur, attente derrière les autres messages comprise. -1 tant que rien n'est mesuré. */
	public int tripMillis() {
		long known = lastTrip, since = measuredSince;
		if (known == 0) return -1;
		return (int) Math.max(1, Math.max(known, since == 0 ? 0 : System.nanoTime() - since) / 1_000_000);
	}

	public long nanosSinceLastReceived() {
		return System.nanoTime() - lastReceived;
	}

	public void sendClose() {
		try {
			write(CLOSE, new byte[] {0x03, (byte) 0xE8}, 0, 2);
		} catch (IOException ignored) {
			// Le correspondant est déjà parti.
		}
	}

	@Override
	public void close() {
		try {
			socket.close();
		} catch (IOException ignored) {
			// Rien de plus à faire.
		}
	}

	private void write(int opcode, byte[] data, int offset, int length) throws IOException {
		byte[] frame = new byte[14 + length];
		int at = 0;
		frame[at++] = (byte) (0x80 | opcode);
		int maskBit = client ? 0x80 : 0;
		if (length < 126) {
			frame[at++] = (byte) (maskBit | length);
		} else if (length < 65536) {
			frame[at++] = (byte) (maskBit | 126);
			frame[at++] = (byte) (length >> 8);
			frame[at++] = (byte) length;
		} else {
			frame[at++] = (byte) (maskBit | 127);
			for (int shift = 56; shift >= 0; shift -= 8) frame[at++] = (byte) ((long) length >> shift);
		}
		byte[] mask = null;
		if (client) {
			mask = new byte[4];
			ThreadLocalRandom.current().nextBytes(mask);
			System.arraycopy(mask, 0, frame, at, 4);
			at += 4;
		}
		System.arraycopy(data, offset, frame, at, length);
		if (client) applyMask(frame, at, length, mask);

		writeLock.lock();
		try {
			if (closeSent) {
				if (opcode == CLOSE) return;
				throw new IOException("connexion fermée");
			}
			if (opcode == CLOSE) closeSent = true;
			out.write(frame, 0, at + length);
			out.flush();
		} finally {
			writeLock.unlock();
		}
	}

	private static void applyMask(byte[] data, int offset, int length, byte[] mask) {
		for (int i = 0; i < length; i++) data[offset + i] ^= mask[i & 3];
	}

	private int readByte() throws IOException {
		int value = in.read();
		if (value < 0) throw new EOFException();
		return value;
	}

	private long readNumber(int bytes) throws IOException {
		long value = 0;
		for (int i = 0; i < bytes; i++) value = value << 8 | readByte();
		return value;
	}

	private byte[] readFully(int length) throws IOException {
		byte[] data = in.readNBytes(length);
		if (data.length != length) throw new EOFException();
		return data;
	}

	private static byte[] concat(byte[] a, byte[] b) {
		byte[] all = java.util.Arrays.copyOf(a, a.length + b.length);
		System.arraycopy(b, 0, all, a.length, b.length);
		return all;
	}

	private static String answerTo(String key) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-1").digest((key + GUID).getBytes(StandardCharsets.US_ASCII));
			return Base64.getEncoder().encodeToString(hash);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Première ligne et seuls en-têtes utiles ; tous les autres sont oubliés. */
	private record Head(String first, String upgrade, String key, String accept) {
		static Head read(InputStream in) throws IOException {
			StringBuilder text = new StringBuilder();
			while (text.length() < 4 || !text.substring(text.length() - 4).equals("\r\n\r\n")) {
				int c = in.read();
				if (c < 0) throw new EOFException("en-têtes incomplets");
				if (text.length() >= MAX_HEADERS) throw new IOException("en-têtes trop longs");
				text.append((char) c);
			}
			String[] lines = text.toString().split("\r\n");
			return new Head(lines.length == 0 ? "" : lines[0], value(lines, "upgrade"),
					value(lines, "sec-websocket-key"), value(lines, "sec-websocket-accept"));
		}

		private static String value(String[] lines, String name) {
			for (String line : lines) {
				int colon = line.indexOf(':');
				if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(name)) return line.substring(colon + 1).trim();
			}
			return null;
		}
	}
}
