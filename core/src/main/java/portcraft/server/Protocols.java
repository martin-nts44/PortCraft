package portcraft.server;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.SortedSet;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonParser;

/** Les versions de Minecraft et leur numéro de protocole : deux versions qui ont le même se rejoignent sans rien installer. */
public final class Protocols {
	public static final int UNKNOWN = -1;

	private static final int FIRST = 767;
	/** À partir de 767, un numéro par ligne. Relevé dans le version.json de chaque version du jeu. */
	private static final List<List<String>> VERSIONS = List.of(
			List.of("1.21", "1.21.1"),
			List.of("1.21.2", "1.21.3"),
			List.of("1.21.4"),
			List.of("1.21.5"),
			List.of("1.21.6"),
			List.of("1.21.7", "1.21.8"),
			List.of("1.21.9", "1.21.10"),
			List.of("1.21.11"),
			List.of("26.1", "26.1.1", "26.1.2"),
			List.of("26.2"),
			List.of("26.3"),
			List.of("26.4"),
			List.of("26.4.1"));

	/** Un numéro qu'aucune version ne porte : un serveur qui dit le comprendre dit oui à tout. */
	private static final int NONSENSE = 1_000_000;
	/** Une réponse prend quelques millisecondes, mais des secondes sur un PC occupé à charger un monde. Le tunnel est plus long à s'ouvrir. */
	private static final int ALL = 10_000;
	private static final int ATTEMPTS = 3;
	private static final int PAUSE = 50;
	/** La réponse contient l'icône du serveur. Le jeu lui-même n'en accepte pas de plus longue. */
	private static final int MAX_ANSWER = 4 * 32767;
	private static final int HANDSHAKE_FOR_STATUS = 1;

	private Protocols() {
	}

	/** {@link #UNKNOWN} pour une version que Portcraft ne connaît pas, ou {@code null}. */
	public static int of(String gameVersion) {
		for (int i = 0; gameVersion != null && i < VERSIONS.size(); i++) if (VERSIONS.get(i).contains(gameVersion)) return FIRST + i;
		return UNKNOWN;
	}

	/** Les versions qui portent ce numéro, la plus ancienne d'abord. Vide s'il est inconnu. */
	public static List<String> versions(int protocol) {
		return protocol < FIRST || protocol >= FIRST + VERSIONS.size() ? List.of() : VERSIONS.get(protocol - FIRST);
	}

	/** La plus récente des versions qui portent ce numéro, ou {@code null} s'il est inconnu. */
	public static String nameOf(int protocol) {
		List<String> versions = versions(protocol);
		return versions.isEmpty() ? null : versions.getLast();
	}

	/**
	 * Les numéros que ce serveur sait traduire, dans l'ordre, le sien compris. Il est le seul à le savoir : on se présente à lui avec chaque
	 * numéro, comme le fait la liste des serveurs du jeu, et il répond par le même s'il le comprend. Bloquant, dix secondes au plus.
	 *
	 * @param port celui où il écoute sur ce PC
	 * @param own son propre numéro, {@link #UNKNOWN} s'il n'est pas connu. C'est la seule réponse quand le serveur se tait ou se contredit.
	 */
	public static List<Integer> accepted(int port, int own) {
		return accepted(port, own, ALL);
	}

	static List<Integer> accepted(int port, int own, int milliseconds) {
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(milliseconds);
		List<Integer> alone = versions(own).isEmpty() ? List.of() : List.of(own);
		int home = ask(port, NONSENSE, deadline);
		// Certains plugins écrivent un faux numéro pour afficher un message à sa place : plus rien n'est sûr.
		if (versions(home).isEmpty() || !alone.isEmpty() && home != own) return alone;
		SortedSet<Integer> accepted = new ConcurrentSkipListSet<>(List.of(home));
		// Toutes ensemble : chacune a ainsi tout le temps qui reste, et une réponse lente n'en fait perdre aucune autre.
		try (ExecutorService questions = Executors.newVirtualThreadPerTaskExecutor()) {
			for (int i = 0; i < VERSIONS.size(); i++) {
				int protocol = FIRST + i;
				if (protocol == home) continue;
				questions.execute(() -> {
					if (ask(port, protocol, deadline) == protocol) accepted.add(protocol);
				});
			}
		}
		return List.copyOf(accepted);
	}

	/** Le numéro que le serveur répond à un jeu qui s'annonce avec celui-ci, ou {@link #UNKNOWN} sans réponse claire. */
	private static int ask(int port, int protocol, long deadline) {
		for (int i = 0; i < ATTEMPTS; i++) {
			try {
				if (i > 0) Thread.sleep(PAUSE);
				return answer(port, protocol, deadline);
			} catch (SocketTimeoutException | RuntimeException e) {
				// Il est l'heure, ou cette réponse n'en est pas une : insister n'y changerait rien.
				return UNKNOWN;
			} catch (IOException e) {
				// Coupé sans réponse : serveur trop occupé un instant, ou « enable-status=false » s'il recommence.
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return UNKNOWN;
			}
		}
		return UNKNOWN;
	}

	private static int answer(int port, int protocol, long end) throws IOException {
		try (Socket socket = new Socket()) {
			socket.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), port), left(end));
			socket.getOutputStream().write(question(port, protocol));
			int length = 0;
			for (int i = 0; ; i++) {
				if (i == 3) throw new IOException("longueur invalide");
				byte part = read(socket, 1, end)[0];
				length |= (part & 0x7F) << 7 * i;
				if (part >= 0) break;
			}
			if (length > MAX_ANSWER) throw new IOException("réponse trop longue");
			ByteBuffer answer = ByteBuffer.wrap(read(socket, length, end));
			if (number(answer) != 0 || number(answer) != answer.remaining()) throw new IOException("réponse inattendue");
			String text = StandardCharsets.UTF_8.decode(answer).toString();
			return JsonParser.parseString(text).getAsJsonObject().getAsJsonObject("version").get("protocol").getAsInt();
		}
	}

	/** Lit exactement ces octets, sans dépasser l'heure prévue même s'ils arrivent un par un. */
	private static byte[] read(Socket socket, int length, long end) throws IOException {
		byte[] bytes = new byte[length];
		for (int done = 0; done < length; ) {
			socket.setSoTimeout(left(end));
			int read = socket.getInputStream().read(bytes, done, length - done);
			if (read < 0) throw new IOException("connexion fermée");
			done += read;
		}
		return bytes;
	}

	private static int left(long end) throws IOException {
		long left = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime());
		if (left <= 0) throw new SocketTimeoutException("temps écoulé");
		return (int) left;
	}

	/** L'annonce d'un jeu qui ne veut que des informations, puis sa demande. */
	private static byte[] question(int port, int protocol) {
		byte[] host = "127.0.0.1".getBytes(StandardCharsets.UTF_8);
		ByteArrayOutputStream handshake = new ByteArrayOutputStream();
		handshake.write(0);
		write(handshake, protocol);
		write(handshake, host.length);
		handshake.writeBytes(host);
		handshake.write(port >> 8);
		handshake.write(port);
		handshake.write(HANDSHAKE_FOR_STATUS);
		ByteArrayOutputStream all = new ByteArrayOutputStream();
		write(all, handshake.size());
		all.writeBytes(handshake.toByteArray());
		all.write(1);
		all.write(0);
		return all.toByteArray();
	}

	private static void write(ByteArrayOutputStream out, int number) {
		for (; (number & ~0x7F) != 0; number >>>= 7) out.write(number & 0x7F | 0x80);
		out.write(number);
	}

	private static int number(ByteBuffer in) throws IOException {
		int value = 0;
		for (int i = 0; i < 5; i++) {
			byte part = in.get();
			value |= (part & 0x7F) << 7 * i;
			if (part >= 0) return value;
		}
		throw new IOException("nombre invalide");
	}
}
