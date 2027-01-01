package portcraft.server;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/** Les versions de Portcraft publiées sur GitHub. Bloquant : hors du fil du jeu. */
public final class Releases {
	/**
	 * Une version à installer.
	 *
	 * @param file le nom du jar
	 * @param sha256 l'empreinte que GitHub a calculée quand ce jar a été publié
	 */
	public record Release(String version, String file, String url, long size, String sha256) {
	}

	/** Remplacés par les tests. */
	static volatile String api = "https://api.github.com";
	static volatile String site = "https://github.com/";

	private static final String PROJECT = "martin-nts44/PortCraft";
	/** Rien d'autre que des chiffres : une version d'essai ne s'installe pas toute seule. */
	private static final Pattern VERSION = Pattern.compile("v?(\\d{1,4}(?:\\.\\d{1,4}){1,3})");
	private static final Pattern DIGEST = Pattern.compile("sha256:([0-9a-fA-F]{64})");
	private static final long MOST = 200L * 1024 * 1024;

	private Releases() {
	}

	/**
	 * La dernière version finie, si elle est plus récente que celle-ci et si elle a un jar pour ce jeu. Sinon {@code null}.
	 *
	 * @param here la version installée
	 * @param loader en minuscules, comme dans {@link portcraft.core.Situation}
	 */
	public static Release newer(String here, String loader, String gameVersion) throws ServerException {
		if (!VERSION.matcher(here).matches()) return null;
		// GitHub n'y met ni les brouillons ni les versions d'essai.
		if (!(Web.json(api + "/repos/" + PROJECT + "/releases/latest") instanceof JsonObject release)) return null;
		Matcher tag = VERSION.matcher(JarInfo.text(release, "tag_name"));
		if (!tag.matches() || Ranges.compareMaven(tag.group(1), here) <= 0) return null;
		String wanted = "portcraft-" + (loader.equals("forge") ? "forge-" + gameVersion + "-" : "") + tag.group(1) + ".jar";
		if (!(release.get("assets") instanceof JsonArray assets)) return null;
		for (JsonElement each : assets) {
			if (!(each instanceof JsonObject asset) || !JarInfo.text(asset, "name").equals(wanted)) continue;
			Matcher digest = DIGEST.matcher(JarInfo.text(asset, "digest"));
			String url = JarInfo.text(asset, "browser_download_url");
			long size = asset.get("size") instanceof JsonPrimitive number && number.isNumber() ? number.getAsLong() : 0;
			// Sans empreinte, rien ne dit que le fichier reçu est le bon.
			if (!digest.matches() || !url.startsWith(site) || size <= 0 || size > MOST) return null;
			return new Release(tag.group(1), wanted, url, size, digest.group(1).toLowerCase(Locale.ROOT));
		}
		return null;
	}

	/** Télécharge ce jar dans ce dossier, qui ne sert qu'à cela, et contrôle son empreinte. Ne refait rien s'il y est déjà. */
	public static Path download(Release release, Path folder) throws ServerException {
		Path target = folder.resolve(release.file);
		try {
			Files.createDirectories(folder);
			if (Files.isRegularFile(target) && Web.hash(target, "SHA-256").equals(release.sha256)) return target;
			// Une version plus ancienne jamais installée, ou un téléchargement coupé avec le jeu.
			try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.{jar,part}")) {
				for (Path file : files) Files.deleteIfExists(file);
			}
		} catch (IOException e) {
			throw new ServerException(ServerException.Reason.FILES, folder.getFileName() + " : " + e, e);
		}
		Web.file(release.url, target, new Web.Hash("SHA-256", release.sha256), release.size, new Progress());
		return target;
	}
}
