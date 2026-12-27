package portcraft.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import portcraft.core.Replace;

/** Les téléchargements : toujours chiffrés, toujours vérifiés quand l'éditeur publie une empreinte, et jamais à moitié écrits. */
public final class Web {
	private static final int TIMEOUT = 30_000;
	private static final int MAX_JSON = 16 * 1024 * 1024;
	private static final int MAX_REDIRECTS = 5;
	/** De quoi écrire le fichier sans remplir le disque au dernier octet. */
	private static final long SPARE_ROOM = 256L * 1024 * 1024;

	/** Les sites demandent aux programmes de dire qui ils sont. Rien sur le joueur n'est envoyé. */
	private static volatile String agent = "portcraft";

	/** Une empreinte publiée par l'éditeur, comme {@code SHA-256}. */
	record Hash(String algorithm, String hex) {
	}

	private Web() {
	}

	/** À appeler au lancement du jeu, avec la version du mod et de quoi joindre son auteur : PaperMC le demande. */
	public static void agent(String text) {
		agent = text;
	}

	static JsonElement json(String url) throws ServerException {
		return json(url, null);
	}

	/** @param body envoyé en POST s'il n'est pas nul */
	static JsonElement json(String url, JsonElement body) throws ServerException {
		try {
			return JsonParser.parseString(text(url, body));
		} catch (JsonParseException e) {
			throw new ServerException(ServerException.Reason.NETWORK, "réponse illisible de " + host(url), e);
		}
	}

	/** Un petit texte, comme une empreinte ou un fichier XML. */
	static String text(String url) throws ServerException {
		return text(url, null);
	}

	private static String text(String url, JsonElement body) throws ServerException {
		HttpURLConnection request = null;
		try {
			request = open(url, body);
			try (InputStream in = request.getInputStream()) {
				byte[] content = in.readNBytes(MAX_JSON + 1);
				if (content.length > MAX_JSON) throw new IOException("réponse trop longue");
				return new String(content, StandardCharsets.UTF_8);
			}
		} catch (IOException e) {
			throw failure(url, e);
		} finally {
			if (request != null) request.disconnect();
		}
	}

	/**
	 * Télécharge un fichier, remplacé d'un coup quand il est complet et vérifié.
	 *
	 * @param expected {@code null} si l'éditeur n'en publie pas
	 */
	static void file(String url, Path target, Hash expected, Progress progress) throws ServerException {
		file(url, target, expected, Long.MAX_VALUE, progress);
	}

	/** @param most taille annoncée par l'éditeur : au-delà, inutile d'attendre la fin pour refuser le fichier */
	static void file(String url, Path target, Hash expected, long most, Progress progress) throws ServerException {
		progress.at(Progress.Step.DOWNLOADING, target.getFileName().toString());
		Path directory = target.toAbsolutePath().getParent();
		Path partial = null;
		HttpURLConnection request = null;
		try {
			Files.createDirectories(directory);
			request = open(url, null);
			long total = request.getContentLengthLong();
			FileStore disk = Files.getFileStore(directory);
			if (total > 0 && disk.getUsableSpace() < total + SPARE_ROOM) {
				throw new ServerException(ServerException.Reason.DISK_FULL, target.getFileName().toString());
			}
			partial = Files.createTempFile(directory, "telechargement-", ".part");
			try (InputStream in = request.getInputStream(); OutputStream out = Files.newOutputStream(partial)) {
				byte[] buffer = new byte[64 * 1024];
				long done = 0;
				int read;
				while ((read = in.read(buffer)) >= 0) {
					progress.check();
					out.write(buffer, 0, read);
					done += read;
					if (done > most) throw new IOException("fichier plus gros qu'annoncé");
					if (total > 0) progress.part((double) done / total);
				}
				if (total > 0 && done != total) throw new IOException("fichier incomplet");
			}
			// Sur le fichier écrit, et non sur ce qui a été reçu : c'est lui qui sera lancé.
			if (expected != null && !hash(partial, expected.algorithm).equalsIgnoreCase(expected.hex)) {
				throw new ServerException(ServerException.Reason.CHECKSUM_MISMATCH, target.getFileName().toString());
			}
			Replace.move(partial, target);
		} catch (IOException e) {
			throw failure(url, e);
		} finally {
			if (request != null) request.disconnect();
			if (partial != null) {
				try {
					Files.deleteIfExists(partial);
				} catch (IOException ignored) {
					// Un fichier temporaire de trop ne gêne rien.
				}
			}
		}
	}

	static String hash(Path file, String algorithm) throws IOException {
		try (InputStream in = Files.newInputStream(file)) {
			MessageDigest digest = MessageDigest.getInstance(algorithm);
			byte[] buffer = new byte[256 * 1024];
			int read;
			while ((read = in.read(buffer)) >= 0) digest.update(buffer, 0, read);
			return HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalArgumentException(algorithm, e);
		}
	}

	/** Suit les redirections à la main : Java, lui, accepterait de passer d'une adresse chiffrée à une autre qui ne l'est pas. */
	private static HttpURLConnection open(String url, JsonElement body) throws IOException {
		URI address = URI.create(url);
		// L'adresse de ce PC ne sert qu'aux essais : un site ne peut pas y renvoyer.
		boolean local = "127.0.0.1".equals(address.getHost());
		for (int i = 0; i <= MAX_REDIRECTS; i++) {
			if (!"https".equals(address.getScheme()) && !(local && "127.0.0.1".equals(address.getHost()))) throw new IOException("adresse non chiffrée");
			HttpURLConnection request = (HttpURLConnection) address.toURL().openConnection();
			request.setConnectTimeout(TIMEOUT);
			request.setReadTimeout(TIMEOUT);
			request.setInstanceFollowRedirects(false);
			request.setRequestProperty("User-Agent", agent);
			if (body != null) {
				request.setRequestMethod("POST");
				request.setDoOutput(true);
				request.setRequestProperty("Content-Type", "application/json");
				try (OutputStream out = request.getOutputStream()) {
					out.write(body.toString().getBytes(StandardCharsets.UTF_8));
				}
			}
			int status = request.getResponseCode();
			if (status == 200) return request;
			String next = request.getHeaderField("Location");
			String wait = request.getHeaderField("X-Ratelimit-Reset");
			request.disconnect();
			if (status == 404 || status == 410) throw new ServerException(ServerException.Reason.NOT_AVAILABLE, address.getHost() + " : " + status);
			if (status == 429) {
				throw new ServerException(ServerException.Reason.NETWORK, address.getHost() + " : trop de demandes, à refaire dans "
						+ (wait != null && wait.matches("\\d{1,5}") ? wait + " secondes" : "quelques minutes"));
			}
			if (status / 100 != 3 || next == null) throw new IOException("réponse HTTP " + status);
			try {
				address = address.resolve(next);
			} catch (IllegalArgumentException e) {
				throw new IOException("redirection illisible", e);
			}
		}
		throw new IOException("trop de redirections");
	}

	private static ServerException failure(String url, IOException e) {
		if (e instanceof ServerException known) return known;
		if (Thread.currentThread().isInterrupted()) return new ServerException(ServerException.Reason.CANCELLED, "annulé", e);
		String message = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
		boolean full = message.contains("no space left") || message.contains("not enough space") || message.contains("espace insuffisant");
		boolean files = e instanceof java.nio.file.FileSystemException;
		return new ServerException(full ? ServerException.Reason.DISK_FULL : files ? ServerException.Reason.FILES : ServerException.Reason.NETWORK,
				host(url) + " : " + e, e);
	}

	private static String host(String url) {
		return String.valueOf(URI.create(url).getHost());
	}
}
