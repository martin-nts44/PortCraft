package portcraft.core;

import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Chiffrement de bout en bout entre l'ami et l'hôte, par-dessus le relais.
 *
 * <p>Échange X25519 à usage unique, mélangé au secret de l'invitation (HKDF-SHA256), puis AES-256-GCM.
 * Le relais ne connaît pas le secret : il ne peut ni lire, ni modifier, ni se faire passer pour l'un des deux.
 */
public final class SecureLink implements Closeable {
	/** Vérification du tunnel par l'hôte lui-même : aucune connexion au jeu n'est ouverte. */
	static final byte PROBE = 1;
	/** Sens ami vers hôte d'une partie. */
	static final byte TO_HOST = 2;
	/** Sens hôte vers ami d'une partie. */
	static final byte TO_GUEST = 3;

	static final int SESSION_BYTES = 16;

	static final int MAX_PLAIN = 32 * 1024;

	private static final byte VERSION = 3;
	private static final int HELLO_HEADER = 2 + 16;
	private static final int KEY_BYTES = 32;
	private static final int TAG_BYTES = 16;
	/** En-tête X.509 fixe d'une clé publique X25519 ; seuls les 32 octets suivants changent. */
	private static final byte[] X25519_HEADER = HexFormat.of().parseHex("302a300506032b656e032100");

	private final WebSocket socket;
	private final byte purpose;
	private final byte[] session;
	private final byte[] binding;
	private final Direction sending;
	private final Direction receiving;

	private SecureLink(WebSocket socket, byte[] hello, byte[] binding, byte[] sendKey, byte[] receiveKey) throws GeneralSecurityException {
		this.socket = socket;
		this.purpose = hello[1];
		this.session = Arrays.copyOfRange(hello, 2, HELLO_HEADER);
		this.binding = binding;
		this.sending = new Direction(Cipher.ENCRYPT_MODE, sendKey);
		this.receiving = new Direction(Cipher.DECRYPT_MODE, receiveKey);
	}

	/**
	 * Adresse de la porte de l'hôte, tirée du secret : sans l'invitation, un visiteur n'obtient qu'une page introuvable.
	 * Le relais la voit passer, mais ne peut pas en déduire le secret.
	 */
	static String path(byte[] secret) {
		try {
			byte[] name = Keys.hmac(secret, "portcraft/path".getBytes(StandardCharsets.US_ASCII));
			return "/" + Base64.getUrlEncoder().withoutPadding().encodeToString(name);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Côté ami. {@code session} est commun aux deux liaisons d'une même partie. */
	static SecureLink connect(WebSocket socket, byte[] secret, byte purpose, byte[] session) throws IOException {
		try {
			KeyPair mine = newKeyPair();
			byte[] hello = new byte[HELLO_HEADER + KEY_BYTES];
			hello[0] = VERSION;
			hello[1] = purpose;
			System.arraycopy(session, 0, hello, 2, SESSION_BYTES);
			System.arraycopy(publicBytes(mine), 0, hello, HELLO_HEADER, KEY_BYTES);
			socket.send(hello, 0, hello.length);

			byte[] answer = socket.receive();
			if (answer != null && answer.length == 1) throw otherVersion();
			if (answer == null || answer.length != KEY_BYTES * 2) throw rejected();
			byte[] theirs = Arrays.copyOf(answer, KEY_BYTES);
			Keys keys = Keys.derive(secret, mine, theirs, hello, theirs);
			if (!MessageDigest.isEqual(keys.hostProof, Arrays.copyOfRange(answer, KEY_BYTES, KEY_BYTES * 2))) throw rejected();
			socket.send(keys.guestProof, 0, KEY_BYTES);
			socket.trust();
			return new SecureLink(socket, hello, keys.binding, keys.guestToHost, keys.hostToGuest);
		} catch (GeneralSecurityException e) {
			throw new IOException("échange de clés impossible", e);
		}
	}

	/** Côté hôte. Échoue si le visiteur ne connaît pas le secret de l'invitation. */
	static SecureLink accept(WebSocket socket, byte[] secret) throws IOException {
		try {
			byte[] hello = socket.receive();
			if (hello != null && hello.length > 0 && hello[0] != VERSION) {
				// Un seul octet : une version de Portcraft qui parle autrement le reconnaît quand même.
				socket.send(new byte[] {VERSION}, 0, 1);
				throw otherVersion();
			}
			if (hello == null || hello.length != HELLO_HEADER + KEY_BYTES) throw rejected();
			if (hello[1] < PROBE || hello[1] > TO_GUEST) throw rejected();

			KeyPair mine = newKeyPair();
			byte[] ours = publicBytes(mine);
			Keys keys = Keys.derive(secret, mine, Arrays.copyOfRange(hello, HELLO_HEADER, hello.length), hello, ours);
			byte[] answer = Arrays.copyOf(ours, KEY_BYTES * 2);
			System.arraycopy(keys.hostProof, 0, answer, KEY_BYTES, KEY_BYTES);
			socket.send(answer, 0, answer.length);

			byte[] proof = socket.receive();
			if (proof == null || !MessageDigest.isEqual(keys.guestProof, proof)) throw rejected();
			socket.trust();
			return new SecureLink(socket, hello, keys.binding, keys.hostToGuest, keys.guestToHost);
		} catch (GeneralSecurityException e) {
			throw new IOException("échange de clés impossible", e);
		}
	}

	byte purpose() {
		return purpose;
	}

	/** Empreinte de cette liaison, identique des deux côtés et différente à chaque connexion. */
	byte[] binding() {
		return binding.clone();
	}

	byte[] session() {
		return session.clone();
	}

	/** À appeler depuis un seul fil à la fois : l'ordre des messages fait partie du chiffrement. */
	public void send(byte[] data, int offset, int length) throws IOException {
		if (length > MAX_PLAIN) throw new IllegalArgumentException("message trop long");
		byte[] sealed = sending.apply(data, offset, length);
		socket.send(sealed, 0, sealed.length);
	}

	/** Annonce que ce côté n'enverra plus rien, sans empêcher l'autre de terminer. */
	public void sendEnd() throws IOException {
		send(new byte[0], 0, 0);
	}

	/** Prochain message, ou {@code null} à la fin. Un message modifié en route lève une exception. */
	public byte[] receive() throws IOException {
		byte[] sealed = socket.receive();
		if (sealed == null) return null;
		byte[] data = receiving.apply(sealed, 0, sealed.length);
		return data.length == 0 ? null : data;
	}

	WebSocket socket() {
		return socket;
	}

	@Override
	public void close() {
		socket.close();
	}

	private static PortcraftException otherVersion() {
		return new PortcraftException(PortcraftException.Reason.OTHER_MOD_VERSION, "autre version de la liaison");
	}

	private static PortcraftException rejected() {
		return new PortcraftException(PortcraftException.Reason.INVITE_EXPIRED, "secret refusé");
	}

	private static KeyPair newKeyPair() throws GeneralSecurityException {
		return KeyPairGenerator.getInstance("X25519").generateKeyPair();
	}

	private static byte[] publicBytes(KeyPair pair) {
		byte[] encoded = pair.getPublic().getEncoded();
		return Arrays.copyOfRange(encoded, encoded.length - KEY_BYTES, encoded.length);
	}

	private record Keys(byte[] binding, byte[] hostToGuest, byte[] guestToHost, byte[] hostProof, byte[] guestProof) {
		static Keys derive(byte[] secret, KeyPair mine, byte[] theirs, byte[] hello, byte[] hostKey) throws GeneralSecurityException {
			byte[] encoded = Arrays.copyOf(X25519_HEADER, X25519_HEADER.length + KEY_BYTES);
			System.arraycopy(theirs, 0, encoded, X25519_HEADER.length, KEY_BYTES);
			KeyAgreement agreement = KeyAgreement.getInstance("X25519");
			agreement.init(mine.getPrivate());
			agreement.doPhase(KeyFactory.getInstance("X25519").generatePublic(new X509EncodedKeySpec(encoded)), true);

			MessageDigest transcript = MessageDigest.getInstance("SHA-256");
			transcript.update("portcraft/3".getBytes(StandardCharsets.US_ASCII));
			transcript.update(hello);
			transcript.update(hostKey);
			byte[] context = transcript.digest();
			byte[] root = hmac(secret, agreement.generateSecret());
			return new Keys(expand(root, context, 5), expand(root, context, 1), expand(root, context, 2), expand(root, context, 3), expand(root, context, 4));
		}

		private static byte[] expand(byte[] root, byte[] context, int label) throws GeneralSecurityException {
			byte[] info = Arrays.copyOf(context, context.length + 2);
			info[context.length] = (byte) label;
			info[context.length + 1] = 1;
			return hmac(root, info);
		}

		private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(key, "HmacSHA256"));
			return mac.doFinal(data);
		}
	}

	/** Un sens de circulation : sa clé, et un compteur qui rend chaque nonce unique. */
	private static final class Direction {
		private final int mode;
		private final SecretKeySpec key;
		private final Cipher cipher;
		private long counter;

		Direction(int mode, byte[] key) throws GeneralSecurityException {
			this.mode = mode;
			this.key = new SecretKeySpec(key, "AES");
			this.cipher = Cipher.getInstance("AES/GCM/NoPadding");
		}

		byte[] apply(byte[] data, int offset, int length) throws IOException {
			try {
				byte[] nonce = new byte[12];
				long value = counter++;
				for (int i = 11; i >= 4; i--, value >>>= 8) nonce[i] = (byte) value;
				cipher.init(mode, key, new GCMParameterSpec(TAG_BYTES * 8, nonce));
				return cipher.doFinal(data, offset, length);
			} catch (GeneralSecurityException e) {
				throw new IOException("message altéré ou illisible", e);
			}
		}
	}
}
