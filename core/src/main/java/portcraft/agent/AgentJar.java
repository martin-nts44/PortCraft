package portcraft.agent;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import portcraft.core.Replace;

/**
 * Fabrique un petit .jar qui ne contient qu'une seule classe de Portcraft : {@link StopAtEnd}, que Java exige sous cette forme pour la
 * charger dans un serveur, ou {@link ModSwap}, qui travaille quand le jeu et ses mods sont fermés.
 */
public final class AgentJar {
	private static final AgentJar STOP = new AgentJar(StopAtEnd.class, "Premain-Class", "stop-");
	private static final AgentJar SWAP = new AgentJar(ModSwap.class, "Main-Class", "mods-");
	/** Une date fixe : le même contenu donne toujours le même fichier. */
	private static final LocalDateTime DATE = LocalDateTime.of(2000, 1, 1, 0, 0);

	private final Class<?> type;
	/** Ce que Java cherche dans le manifeste pour savoir quoi lancer. */
	private final String key;
	private final String prefix;

	private AgentJar(Class<?> type, String key, String prefix) {
		this.type = type;
		this.key = key;
		this.prefix = prefix;
	}

	/**
	 * Renvoie le .jar de {@link StopAtEnd}, écrit seulement s'il manque ou s'il est abîmé. Son nom dépend de son contenu : après une mise à
	 * jour du mod, il n'y a jamais à remplacer celui qu'un serveur encore allumé tient ouvert.
	 */
	public static Path install(Path directory) throws IOException {
		return STOP.write(directory);
	}

	/** Même chose sous un nom choisi, pour un dossier dont le serveur ne peut pas être allumé en ce moment. */
	public static void installAs(Path file) throws IOException {
		write(file.toAbsolutePath(), STOP.build());
	}

	/** Renvoie le .jar de {@link ModSwap}, écrit de la même façon. */
	public static Path installSwap(Path directory) throws IOException {
		return SWAP.write(directory);
	}

	private Path write(Path directory) throws IOException {
		byte[] content = build();
		Path file = directory.resolve(prefix + fingerprint(content) + ".jar").toAbsolutePath();
		write(file, content);
		return file;
	}

	private static void write(Path file, byte[] content) throws IOException {
		if (holds(file, content)) return;
		Files.createDirectories(file.getParent());
		Path partial = Files.createTempFile(file.getParent(), "programme-", ".part");
		try {
			Files.write(partial, content);
			Replace.move(partial, file);
		} catch (IOException e) {
			// Un autre jeu ouvert a pu l'écrire au même moment, et son programme l'utilise déjà.
			if (!holds(file, content)) throw e;
		} finally {
			Files.deleteIfExists(partial);
		}
	}

	private static boolean holds(Path file, byte[] content) throws IOException {
		return Files.isRegularFile(file) && Files.size(file) == content.length && Arrays.equals(Files.readAllBytes(file), content);
	}

	private byte[] build() throws IOException {
		ByteArrayOutputStream content = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(content)) {
			add(zip, "META-INF/MANIFEST.MF", ("Manifest-Version: 1.0\r\n" + key + ": " + type.getName() + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
			add(zip, type.getName().replace('.', '/') + ".class", code());
		}
		return content.toByteArray();
	}

	private byte[] code() throws IOException {
		try (InputStream in = type.getResourceAsStream(type.getSimpleName() + ".class")) {
			if (in == null) throw new FileNotFoundException(type.getName());
			return in.readAllBytes();
		}
	}

	private static void add(ZipOutputStream zip, String name, byte[] content) throws IOException {
		ZipEntry entry = new ZipEntry(name);
		entry.setTimeLocal(DATE);
		zip.putNextEntry(entry);
		zip.write(content);
		zip.closeEntry();
	}

	private static String fingerprint(byte[] content) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content), 0, 6);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
