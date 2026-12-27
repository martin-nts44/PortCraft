package portcraft.core;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Code d'invitation : le nom du tunnel, un secret tiré au hasard, la version du jeu de l'hôte et l'identifiant du monde.
 * Il ne contient aucune adresse IP. Quiconque possède le code peut entrer dans le monde.
 */
public final class Invite {
	public static final String PREFIX = "PORTCRAFT-";
	public static final int SECRET_BYTES = 16;

	/** À changer avec {@link SecureLink}, pour que deux versions du mod qui ne se comprennent pas le disent clairement. */
	private static final byte FORMAT = 4;
	private static final int WORLD_BYTES = 8;
	private static final int CHECK_BYTES = 4;
	private static final Pattern IN_TEXT = Pattern.compile("(?:PORTCRAFT-|\\.trycloudflare\\.com" + InvitePage.PATH + "#)([A-Za-z0-9_-]{20,400})");
	private static final Pattern TUNNEL = Pattern.compile("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?");
	private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9.+_ -]{1,40}");
	private static final Pattern WORLD = Pattern.compile("[0-9a-f]{" + 2 * WORLD_BYTES + "}");

	private final String tunnel;
	private final byte[] secret;
	private final int protocol;
	private final String gameVersion;
	private final String world;

	public Invite(String tunnel, byte[] secret, int protocol, String gameVersion, String world) {
		if (!TUNNEL.matcher(tunnel).matches()) throw new IllegalArgumentException("tunnel");
		if (secret.length != SECRET_BYTES) throw new IllegalArgumentException("secret");
		if (!validVersion(gameVersion)) throw new IllegalArgumentException("gameVersion");
		if (!validWorld(world)) throw new IllegalArgumentException("world");
		this.tunnel = tunnel;
		this.secret = secret.clone();
		this.protocol = protocol;
		this.gameVersion = gameVersion;
		this.world = world;
	}

	public static byte[] newSecret() {
		byte[] secret = new byte[SECRET_BYTES];
		new SecureRandom().nextBytes(secret);
		return secret;
	}

	/** Un identifiant pour un monde qui n'en a pas encore. Tiré au hasard : il ne dit rien de l'hôte ni de son PC. */
	public static String newWorld() {
		byte[] world = new byte[WORLD_BYTES];
		new SecureRandom().nextBytes(world);
		return HexFormat.of().formatHex(world);
	}

	static boolean validVersion(String gameVersion) {
		return VERSION.matcher(gameVersion).matches();
	}

	public static boolean validWorld(String world) {
		return world != null && WORLD.matcher(world).matches();
	}

	/** Le domaine est fixe : un code piégé ne peut pas envoyer un joueur vers un autre site. */
	public String host() {
		return tunnel + Cloudflared.DOMAIN;
	}

	public byte[] secret() {
		return secret.clone();
	}

	public int protocol() {
		return protocol;
	}

	public String gameVersion() {
		return gameVersion;
	}

	/**
	 * Le même à chaque partage d'un même monde, alors que le tunnel et le secret changent : l'ami peut ainsi retrouver
	 * ce que ses mods ont gardé de ce monde.
	 */
	public String world() {
		return world;
	}

	/**
	 * Une adresse de ce PC propre à ce monde. Rien ne s'y connecte : elle ne sert que d'étiquette aux mods qui rangent leurs
	 * données d'après l'adresse du serveur. La vraie, 127.0.0.1 et un port au hasard, est la même pour tous les hôtes et change
	 * à chaque partie.
	 */
	public String label() {
		byte[] id = HexFormat.of().parseHex(world);
		return "127." + (1 + (id[0] & 0xFF) % 254) + "." + (id[1] & 0xFF) + "." + (1 + (id[2] & 0xFF) % 254);
	}

	/** Le lien à envoyer : à coller dans le mod, ou à ouvrir dans un navigateur pour savoir comment l'installer. */
	public String link() {
		return "https://" + host() + InvitePage.PATH + "#" + encode().substring(PREFIX.length());
	}

	public String encode() {
		byte[] version = gameVersion.getBytes(StandardCharsets.US_ASCII);
		byte[] name = tunnel.getBytes(StandardCharsets.US_ASCII);
		ByteBuffer body = ByteBuffer.allocate(1 + SECRET_BYTES + 4 + 1 + version.length + WORLD_BYTES + name.length);
		// La page d'invitation lit elle aussi le début, jusqu'à la version du jeu.
		body.put(FORMAT).put(secret).putInt(protocol).put((byte) version.length).put(version).put(HexFormat.of().parseHex(world)).put(name);
		byte[] bytes = body.array();
		byte[] full = Arrays.copyOf(bytes, bytes.length + CHECK_BYTES);
		System.arraycopy(checksum(bytes), 0, full, bytes.length, CHECK_BYTES);
		return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(full);
	}

	/** Accepte un code, un lien, ou un message entier qui en contient un. */
	public static Invite decode(String text) throws PortcraftException {
		Matcher found = IN_TEXT.matcher(text == null ? "" : text);
		if (!found.find()) throw bad("aucun code dans le texte");
		try {
			byte[] full = Base64.getUrlDecoder().decode(found.group(1));
			if (full.length < 1 + SECRET_BYTES + 4 + CHECK_BYTES) throw bad("code trop court");
			byte[] body = Arrays.copyOf(full, full.length - CHECK_BYTES);
			byte[] check = Arrays.copyOfRange(full, body.length, full.length);
			if (!Arrays.equals(check, Arrays.copyOf(checksum(body), CHECK_BYTES))) throw bad("code incomplet ou modifié");

			ByteBuffer in = ByteBuffer.wrap(body);
			if (in.get() != FORMAT) throw new PortcraftException(PortcraftException.Reason.OTHER_MOD_VERSION, "format inconnu");
			byte[] secret = new byte[SECRET_BYTES];
			in.get(secret);
			int protocol = in.getInt();
			byte[] version = new byte[in.get() & 0xFF];
			in.get(version);
			byte[] world = new byte[WORLD_BYTES];
			in.get(world);
			byte[] name = new byte[in.remaining()];
			in.get(name);
			return new Invite(new String(name, StandardCharsets.US_ASCII), secret, protocol,
					new String(version, StandardCharsets.US_ASCII), HexFormat.of().formatHex(world));
		} catch (IllegalArgumentException | java.nio.BufferUnderflowException e) {
			throw bad("contenu invalide");
		}
	}

	/** Le secret ne doit jamais finir dans un journal. */
	@Override
	public String toString() {
		return "Invite[" + gameVersion + "]";
	}

	private static PortcraftException bad(String detail) {
		return new PortcraftException(PortcraftException.Reason.BAD_CODE, detail);
	}

	private static byte[] checksum(byte[] body) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(body);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
