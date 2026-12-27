package portcraft.server;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/** Lit quelques petits fichiers d'un .jar. Il peut être énorme, abîmé ou piégé : tout ce qui en est lu est borné. */
final class Jar implements Closeable {
	/** Large pour une fiche de mod ou de plugin. Le manifeste du jeu fait 3 Mo, mais seul son début sert. */
	private static final int MAX_TEXT = 256 * 1024;
	/** Java garde toute la table des matières en mémoire. Celle du jeu, avec ses 23 000 fichiers, fait 2 Mo. */
	private static final long MAX_TABLE = 32 * 1024 * 1024;
	private static final int END_SIZE = 22;
	private static final int END_MARK = 0x06054b50;

	private final ZipFile zip;
	private Map<String, String> manifest;

	private Jar(ZipFile zip) {
		this.zip = zip;
	}

	/** Renvoie {@code null} si ce fichier n'est pas une archive, et échoue s'il en est une mais qu'elle est abîmée. */
	static Jar open(Path file) throws ServerException {
		try {
			return isArchive(file) ? new Jar(new ZipFile(file.toFile())) : null;
		} catch (IOException e) {
			throw new ServerException(ServerException.Reason.FILES, file.getFileName() + " est abîmé, incomplet ou illisible", e);
		}
	}

	/** Contrôle la taille de la table des matières avant que Java ne la charge. */
	private static boolean isArchive(Path file) throws IOException {
		try (SeekableByteChannel in = Files.newByteChannel(file)) {
			ByteBuffer end = read(in, Math.max(0, in.size() - END_SIZE - 0xffff), END_SIZE + 0xffff);
			boolean found = false;
			for (int i = end.limit() - END_SIZE; i >= 0; i--) {
				if (end.getInt(i) != END_MARK) continue;
				if (Integer.toUnsignedLong(end.getInt(i + 12)) > MAX_TABLE) throw new ZipException("table des matières trop grande");
				found = true;
			}
			if (found) return true;
			ByteBuffer start = read(in, 0, 2);
			if (start.limit() == 2 && start.get(0) == 'P' && start.get(1) == 'K') throw new ZipException("la fin du fichier manque");
			return false;
		}
	}

	private static ByteBuffer read(SeekableByteChannel in, long position, int length) throws IOException {
		ByteBuffer buffer = ByteBuffer.allocate((int) Math.min(length, in.size() - position)).order(ByteOrder.LITTLE_ENDIAN);
		in.position(position);
		while (buffer.hasRemaining() && in.read(buffer) >= 0) {
			// Un disque peut répondre en plusieurs fois.
		}
		return buffer.flip();
	}

	boolean has(String name) {
		ZipEntry entry = zip.getEntry(name);
		return entry != null && !entry.isDirectory();
	}

	/** Le début d'un fichier texte, ou {@code null} s'il manque ou ne se lit pas. */
	String text(String name) {
		if (!has(name)) return null;
		try (InputStream in = zip.getInputStream(zip.getEntry(name))) {
			String text = new String(in.readNBytes(MAX_TEXT), StandardCharsets.UTF_8);
			return text.startsWith("\ufeff") ? text.substring(1) : text;
		} catch (IOException e) {
			return null;
		}
	}

	/** Un fichier entier, à lire au fil de l'eau : il peut être énorme. {@code null} s'il manque. */
	InputStream stream(String name) throws IOException {
		return has(name) ? zip.getInputStream(zip.getEntry(name)) : null;
	}

	/** Une valeur de la partie principale du manifeste, ou un texte vide. */
	String manifest(String key) {
		if (manifest == null) manifest = parse(text("META-INF/MANIFEST.MF"));
		return manifest.getOrDefault(key, "");
	}

	static Map<String, String> parse(String text) {
		Map<String, String> values = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		if (text == null) return values;
		String key = null;
		StringBuilder value = new StringBuilder();
		for (String line : (Iterable<String>) text.lines()::iterator) {
			if (line.isEmpty()) break;
			if (line.charAt(0) == ' ') {
				// Le manifeste coupe ses lignes à 72 caractères : celle-ci est la suite de la précédente.
				value.append(line, 1, line.length());
				continue;
			}
			if (key != null) values.putIfAbsent(key, value.toString().strip());
			int colon = line.indexOf(':');
			key = colon > 0 ? line.substring(0, colon) : null;
			value.setLength(0);
			value.append(line, colon + 1, line.length());
		}
		if (key != null) values.putIfAbsent(key, value.toString().strip());
		return values;
	}

	@Override
	public void close() {
		try {
			zip.close();
		} catch (IOException e) {
			// Ouvert en lecture seule : rien à perdre.
		}
	}
}
