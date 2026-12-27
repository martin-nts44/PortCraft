package portcraft.agent;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * Chargé dans le serveur, à côté de Minecraft. Quand le jeu se ferme ou plante, l'entrée du serveur se termine, et un serveur
 * n'en fait rien : il resterait allumé, sans fenêtre, avec sa mémoire et son port. Cette entrée ajoute alors un dernier « stop »,
 * et le serveur enregistre le monde puis s'arrête de lui-même.
 *
 * <p>Une seule classe, qui ne dépend de rien : {@link AgentJar} la copie seule dans un .jar.
 */
public final class StopAtEnd extends InputStream {
	/** Le premier saut de ligne termine une commande que le jeu n'aurait pas fini d'envoyer. */
	private static final byte[] LAST = { '\n', 's', 't', 'o', 'p', '\n' };

	private final InputStream real;
	private volatile boolean ended;
	private int given;

	public StopAtEnd(InputStream real) {
		this.real = real;
	}

	/** Appelée par Java avant le serveur. */
	public static void premain(String options) {
		System.setIn(new StopAtEnd(System.in));
	}

	@Override
	public int read() {
		byte[] one = new byte[1];
		return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
	}

	@Override
	public int read(byte[] target, int offset, int length) {
		Objects.checkFromIndexSize(offset, length, target.length);
		if (length == 0) return 0;
		if (!ended) {
			int count = readReal(target, offset, length);
			if (count >= 0) return count;
			ended = true;
		}
		// Le verrou n'est jamais tenu pendant une lecture qui attend.
		synchronized (this) {
			if (given == LAST.length) return -1;
			int count = Math.min(length, LAST.length - given);
			System.arraycopy(LAST, given, target, offset, count);
			given += count;
			return count;
		}
	}

	/** Une entrée cassée ne donnera plus rien non plus : c'est aussi une fin. */
	private int readReal(byte[] target, int offset, int length) {
		try {
			return real.read(target, offset, length);
		} catch (IOException e) {
			return -1;
		}
	}

	@Override
	public int available() {
		if (!ended) {
			try {
				return real.available();
			} catch (IOException e) {
				return 0;
			}
		}
		synchronized (this) {
			return LAST.length - given;
		}
	}
}
