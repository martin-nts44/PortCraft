package portcraft.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * La clé Ed25519 propre à cette installation de Minecraft. Elle permet à un hôte de reconnaître un ami d'une fois sur
 * l'autre, même si quelqu'un d'autre prend son pseudo. La clé privée ne quitte jamais ce PC.
 */
public final class Identity {
	static final int PUBLIC_BYTES = 32;
	static final int SIGNATURE_BYTES = 64;

	/** En-tête X.509 fixe d'une clé publique Ed25519 ; seuls les 32 octets suivants changent. */
	private static final byte[] HEADER = HexFormat.of().parseHex("302a300506032b6570032100");

	private final PrivateKey privateKey;
	private final byte[] publicKey;

	private Identity(PrivateKey privateKey, byte[] publicKey) {
		this.privateKey = privateKey;
		this.publicKey = publicKey;
	}

	/** Un fichier illisible est mis de côté : les hôtes verront alors un nouveau joueur. */
	public static Identity loadOrCreate(Path file) throws IOException {
		if (Files.exists(file)) {
			try {
				return load(file);
			} catch (GeneralSecurityException | IllegalArgumentException e) {
				Files.move(file, file.resolveSibling(file.getFileName() + ".illisible"), StandardCopyOption.REPLACE_EXISTING);
			}
		}
		return create(file);
	}

	private static Identity load(Path file) throws IOException, GeneralSecurityException {
		List<String> lines = Files.readAllLines(file, StandardCharsets.US_ASCII);
		if (lines.size() < 2) throw new IllegalArgumentException("fichier incomplet");
		Base64.Decoder base64 = Base64.getDecoder();
		PrivateKey key = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(base64.decode(lines.get(0))));
		Identity identity = new Identity(key, base64.decode(lines.get(1)));
		byte[] test = {1};
		if (!verify(identity.publicKey, test, identity.sign(test))) throw new IllegalArgumentException("clés dépareillées");
		return identity;
	}

	private static Identity create(Path file) throws IOException {
		try {
			KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
			byte[] encoded = pair.getPublic().getEncoded();
			byte[] publicKey = Arrays.copyOfRange(encoded, encoded.length - PUBLIC_BYTES, encoded.length);
			Base64.Encoder base64 = Base64.getEncoder();
			Path directory = file.toAbsolutePath().getParent();
			Files.createDirectories(directory);
			// createTempFile réserve la lecture au propriétaire sur macOS et Linux.
			Path partial = Files.createTempFile(directory, "identite-", ".part");
			Files.writeString(partial, base64.encodeToString(pair.getPrivate().getEncoded()) + "\n" + base64.encodeToString(publicKey) + "\n");
			Replace.move(partial, file);
			return new Identity(pair.getPrivate(), publicKey);
		} catch (GeneralSecurityException e) {
			throw new IOException("création de la clé impossible", e);
		}
	}

	byte[] publicKey() {
		return publicKey.clone();
	}

	byte[] sign(byte[] message) throws GeneralSecurityException {
		Signature signature = Signature.getInstance("Ed25519");
		signature.initSign(privateKey);
		signature.update(message);
		return signature.sign();
	}

	static boolean verify(byte[] publicKey, byte[] message, byte[] proof) {
		try {
			if (publicKey.length != PUBLIC_BYTES || proof.length != SIGNATURE_BYTES) return false;
			byte[] encoded = Arrays.copyOf(HEADER, HEADER.length + PUBLIC_BYTES);
			System.arraycopy(publicKey, 0, encoded, HEADER.length, PUBLIC_BYTES);
			Signature signature = Signature.getInstance("Ed25519");
			signature.initVerify(KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(encoded)));
			signature.update(message);
			return signature.verify(proof);
		} catch (GeneralSecurityException e) {
			return false;
		}
	}

	/** L'identifiant sous lequel un hôte connaît le propriétaire de cette clé. */
	static String idOf(byte[] publicKey) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(publicKey);
			return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(hash, 18));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}
}
