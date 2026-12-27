package portcraft.core;

import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Le début d'une connexion à Minecraft, encore en clair et identique de 1.21 à 26.4.1 : une annonce (Handshake), puis le pseudo
 * (Login Start). Tout ce qui sort des bornes du jeu est refusé : le serveur ne doit pas pouvoir y lire autre chose que nous.
 *
 * @param name pseudo demandé, ou {@code null} pour une simple demande d'informations, qui ne permet pas d'entrer
 */
record Greeting(String name) {
	private static final int STATUS = 1;
	private static final int LOGIN = 2;
	private static final int TRANSFER = 3;

	/** Jusqu'à trois octets par caractère, comme le jeu. Une adresse compte 255 caractères au plus, 1024 depuis 26.4. */
	private static final int MAX_HOST = 3 * 1024;
	private static final int MAX_NAME = 3 * 16;
	private static final int UUID_BYTES = 16;
	/** Numéro du paquet, version, longueur et texte de l'adresse, port, intention. */
	private static final int MAX_HANDSHAKE = 1 + 5 + 2 + MAX_HOST + 2 + 1;
	private static final int MAX_LOGIN = 1 + 1 + MAX_NAME + UUID_BYTES;

	/** {@code null} tant que tout n'est pas arrivé. Échoue dès que ces octets ne peuvent plus être ceux du jeu. */
	static Greeting read(byte[] received) throws IOException {
		try {
			ByteBuffer in = ByteBuffer.wrap(received);
			ByteBuffer handshake = packet(in, MAX_HANDSHAKE);
			if (handshake == null) return null;
			number(handshake); // La version : l'ami l'a déjà comparée à celle de l'invitation.
			String host = text(handshake, MAX_HOST);
			// Un proxy y ajoute l'identité du joueur, et certains serveurs la croient sur parole : personne ne doit pouvoir l'inventer.
			if (host.split("\0").length > 2) throw new IOException("identité glissée dans l'adresse");
			handshake.getShort();
			int intent = number(handshake);
			end(handshake);
			if (intent == STATUS) return new Greeting(null);
			if (intent != LOGIN && intent != TRANSFER) throw new IOException("intention inconnue");

			ByteBuffer login = packet(in, MAX_LOGIN);
			if (login == null) return null;
			String name = text(login, MAX_NAME);
			login.position(login.position() + UUID_BYTES);
			end(login);
			return new Greeting(name);
		} catch (BufferUnderflowException | IllegalArgumentException e) {
			throw new IOException("paquet trop court", e);
		}
	}

	/** Le contenu du prochain paquet, ou {@code null} s'il n'est pas encore entier. Ces deux-là portent le numéro 0. */
	private static ByteBuffer packet(ByteBuffer in, int max) throws IOException {
		int length = 0;
		for (int i = 0; ; i++) {
			if (i == 3) throw new IOException("longueur invalide");
			if (!in.hasRemaining()) return null;
			byte part = in.get();
			length |= (part & 0x7F) << 7 * i;
			if (part < 0) continue;
			if (part == 0 || length > max) throw new IOException("longueur invalide");
			break;
		}
		// Vu dès que possible : inutile d'attendre la suite de ce qui n'est pas Minecraft.
		if (in.hasRemaining() && in.get(in.position()) != 0) throw new IOException("paquet inattendu");
		if (in.remaining() < length) return null;
		ByteBuffer packet = in.slice(in.position() + 1, length - 1);
		in.position(in.position() + length);
		return packet;
	}

	/** Un entier de un à cinq octets. Le jeu n'écrit jamais d'octet inutile à la fin. */
	private static int number(ByteBuffer in) throws IOException {
		int value = 0;
		for (int i = 0; i < 5; i++) {
			byte part = in.get();
			value |= (part & 0x7F) << 7 * i;
			if (part < 0) continue;
			if (i > 0 && part == 0 || i == 4 && part > 0x0F) break;
			return value;
		}
		throw new IOException("nombre invalide");
	}

	private static String text(ByteBuffer in, int max) throws IOException {
		int length = number(in);
		if (length < 0 || length > max) throw new IOException("texte trop long");
		byte[] text = new byte[length];
		in.get(text);
		return new String(text, StandardCharsets.UTF_8);
	}

	private static void end(ByteBuffer packet) throws IOException {
		if (packet.hasRemaining()) throw new IOException("paquet trop long");
	}

	/** Le paquet qui referme la connexion avec une explication, que Minecraft affiche à l'ami. Sa langue n'est pas connue. */
	static byte[] wrongName() {
		byte[] reason = ("{\"text\":\"Ton pseudo n'est pas celui annoncé par Portcraft. Relance le jeu, puis réessaie.\\n"
				+ "Your name isn't the one Portcraft announced. Restart the game, then try again.\"}").getBytes(StandardCharsets.UTF_8);
		// Entre 128 et 16383, une longueur tient toujours sur deux octets.
		int body = 1 + 2 + reason.length;
		return ByteBuffer.allocate(2 + body).put(twoBytes(body)).put((byte) 0).put(twoBytes(reason.length)).put(reason).array();
	}

	private static byte[] twoBytes(int length) {
		return new byte[] {(byte) (length | 0x80), (byte) (length >> 7)};
	}
}
