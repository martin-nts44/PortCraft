package portcraft.mods;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import portcraft.core.Replace;

/**
 * Les empreintes des mods, gardées d'une partie à l'autre : relire un gros pack prend une vingtaine de secondes. Un fichier qui a changé
 * de taille ou de date est relu. Lit des fichiers entiers : hors du fil du jeu.
 */
public final class HashCache {
	/** @param size en octets */
	public record Hashes(String sha512, String sha1, long size) {
	}

	private record Entry(long size, long time, String sha512, String sha1) {
	}

	private static final int MAX_ENTRIES = 5000;
	private static final long MAX_SIZE = 4 * 1024 * 1024;
	private static final Pattern SHA1 = Pattern.compile("[0-9a-f]{40}");

	private final Path file;
	/** Les chemins sont donnés par rapport à ce dossier : ils ne disent rien du PC, et survivent à un déménagement. */
	private final Path base;
	private final Map<String, Entry> entries = new LinkedHashMap<>();
	private boolean changed;

	private HashCache(Path file) {
		this.file = file;
		this.base = file.toAbsolutePath().normalize().getParent();
	}

	/** Un fichier absent ou abîmé donne un cache vide. */
	public static HashCache open(Path file) {
		HashCache cache = new HashCache(file);
		try {
			if (Files.isRegularFile(file) && Files.size(file) <= MAX_SIZE) cache.load();
		} catch (IOException | RuntimeException e) {
			// Il ne sert qu'à gagner du temps.
			cache.entries.clear();
		}
		return cache;
	}

	private void load() throws IOException {
		try (Reader text = Files.newBufferedReader(file); JsonReader in = new JsonReader(text)) {
			in.beginObject();
			while (in.hasNext()) {
				String path = in.nextName();
				in.beginArray();
				Entry entry = new Entry(in.nextLong(), in.nextLong(), in.nextString(), in.nextString());
				in.endArray();
				if (Bounds.SHA512.matcher(entry.sha512).matches() && SHA1.matcher(entry.sha1).matches()) entries.put(path, entry);
			}
			in.endObject();
		}
	}

	/** Bloquant. Échoue avec {@link InterruptedIOException} si le fil est interrompu. */
	public synchronized Hashes of(Path jar) throws IOException {
		String key = key(jar);
		BasicFileAttributes now = Files.readAttributes(jar, BasicFileAttributes.class);
		Entry known = entries.get(key);
		if (known == null || known.size != now.size() || known.time != now.lastModifiedTime().toMillis()) {
			known = read(jar, now);
			entries.remove(key);
			entries.put(key, known);
			changed = true;
		}
		return new Hashes(known.sha512, known.sha1, known.size);
	}

	private String key(Path jar) {
		Path path = jar.toAbsolutePath().normalize();
		try {
			return base.relativize(path).toString().replace('\\', '/');
		} catch (IllegalArgumentException e) {
			// Sur un autre disque.
			return path.toString();
		}
	}

	private static Entry read(Path jar, BasicFileAttributes now) throws IOException {
		try (InputStream in = Files.newInputStream(jar)) {
			MessageDigest sha512 = MessageDigest.getInstance("SHA-512");
			MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
			byte[] buffer = new byte[256 * 1024];
			long size = 0;
			for (int read; (read = in.read(buffer)) >= 0; size += read) {
				if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
				sha512.update(buffer, 0, read);
				sha1.update(buffer, 0, read);
			}
			if (size != now.size()) throw new IOException("fichier en cours d'écriture");
			return new Entry(size, now.lastModifiedTime().toMillis(), HexFormat.of().formatHex(sha512.digest()), HexFormat.of().formatHex(sha1.digest()));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Écrit ce qui a changé, sans les fichiers qui ne sont plus là. Un échec est sans gravité. */
	public synchronized void save() {
		if (!changed) return;
		Path partial = null;
		try {
			entries.keySet().removeIf(path -> !Files.exists(base.resolve(path)));
			Files.createDirectories(base);
			partial = Files.createTempFile(base, "portcraft-", ".part");
			try (Writer text = Files.newBufferedWriter(partial, StandardCharsets.UTF_8); JsonWriter out = new JsonWriter(text)) {
				out.beginObject();
				// Les plus récentes : elles sont à la fin.
				for (Map.Entry<String, Entry> each : entries.entrySet().stream().skip(Math.max(0, entries.size() - MAX_ENTRIES)).toList()) {
					Entry entry = each.getValue();
					out.name(each.getKey()).beginArray().value(entry.size).value(entry.time).value(entry.sha512).value(entry.sha1).endArray();
				}
				out.endObject();
			}
			Replace.move(partial, file);
			changed = false;
		} catch (IOException | RuntimeException e) {
			// Ces fichiers seront simplement relus.
		} finally {
			try {
				if (partial != null) Files.deleteIfExists(partial);
			} catch (IOException e) {
				// Un petit fichier temporaire de trop.
			}
		}
	}
}
