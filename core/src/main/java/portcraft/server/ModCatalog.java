package portcraft.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import portcraft.server.ServerException.Reason;

/**
 * Retrouve sur Modrinth un fichier précis, déjà choisi par quelqu'un d'autre. {@link Modrinth}, lui, choisit la version qui convient.
 * Tout est bloquant : hors du fil du jeu.
 */
public final class ModCatalog {
	/** Empreintes ou projets par demande. */
	private static final int BATCH = 100;

	/**
	 * Un fichier publié sur Modrinth. Tout y vient de Modrinth, et tout est contrôlé.
	 *
	 * @param label la version, écrite librement par l'auteur
	 * @param size en octets
	 */
	public record Published(String project, String label, List<String> loaders, List<String> gameVersions, String file, String url, long size, String sha1,
			String sha512) {
		/** Vrai si l'auteur l'annonce pour ce chargeur. Quilt lit aussi les mods de Fabric. */
		public boolean loadsOn(String loader) {
			return !Collections.disjoint(loaders, ModCatalog.loaders(loader));
		}
	}

	private ModCatalog() {
	}

	/** Les fichiers que Modrinth reconnaît à leur SHA-512, en aussi peu de demandes que possible. Les autres sont absents de la réponse. */
	public static Map<String, Published> byHash(Collection<String> hashes, Progress progress) throws ServerException {
		List<String> all = hashes.stream().filter(hash -> hash.matches("[0-9a-f]{128}")).distinct().toList();
		Map<String, Published> known = new HashMap<>();
		for (int i = 0; i < all.size(); i += BATCH) {
			progress.check();
			JsonObject question = new JsonObject();
			question.add("hashes", Modrinth.array(all.subList(i, Math.min(all.size(), i + BATCH))));
			question.addProperty("algorithm", "sha512");
			for (Map.Entry<String, JsonElement> entry : Modrinth.object(Web.json(Modrinth.api + "/version_files", question)).entrySet()) {
				String hash = JarInfo.lower(entry.getKey());
				if (!(entry.getValue() instanceof JsonObject version) || !all.contains(hash)) continue;
				for (JsonObject file : Modrinth.objects(version, "files")) {
					// Une version peut réunir plusieurs fichiers : seul celui demandé compte.
					Published published = published(version, file);
					if (published != null && published.sha512.equals(hash)) known.put(hash, published);
				}
			}
		}
		return known;
	}

	/**
	 * Une autre copie de la même version, dans le projet qui porte l'un de ces noms, ou {@code null}. Un nom peut être celui d'un tout autre
	 * mod, et une version s'écrit librement : le fichier reçu doit donc encore être lu et contrôlé.
	 */
	public static Published byName(Collection<String> names, String version, String loader, String gameVersion) throws ServerException {
		if (version.isEmpty()) return null;
		// La version, seule ou entourée d'autres indications, comme dans « fabric-v1.2.3+1.21.1 », mais pas dans « 1.2.3-beta ».
		Pattern inside = Pattern.compile("(?<![0-9.a-uw-z])" + Pattern.quote(version) + "(?![0-9a-z]|\\.[0-9]|-(?:alpha|beta|pre|rc|snapshot))", Pattern.CASE_INSENSITIVE);
		for (String name : new LinkedHashSet<>(names)) {
			JsonArray answer = versions(name, loader, gameVersion);
			Published near = null;
			for (JsonElement element : answer) {
				if (!(element instanceof JsonObject json)) continue;
				List<JsonObject> files = Modrinth.objects(json, "files");
				if (files.isEmpty()) continue;
				JsonObject main = files.stream().filter(file -> Modrinth.bool(file, "primary")).findFirst().orElse(files.getFirst());
				Published published = published(json, main);
				if (published == null || !published.loadsOn(loader) || !published.gameVersions.contains(gameVersion)) continue;
				if (published.label.equals(version)) return published;
				if (near == null && (inside.matcher(published.label).find() || inside.matcher(published.file).find())) near = published;
			}
			if (near != null) return near;
		}
		return null;
	}

	private static JsonArray versions(String name, String loader, String gameVersion) throws ServerException {
		String project;
		try {
			project = Modrinth.id(name);
		} catch (ServerException e) {
			// Ce nom n'est pas celui d'un projet.
			return new JsonArray();
		}
		try {
			return Web.json(Modrinth.api + "/project/" + project + "/version?loaders=" + Modrinth.encode(Modrinth.array(loaders(loader)).toString())
					+ "&game_versions=" + Modrinth.encode(Modrinth.array(List.of(gameVersion)).toString())
					+ "&include_changelog=false") instanceof JsonArray array ? array : new JsonArray();
		} catch (ServerException e) {
			if (e.reason() != Reason.NOT_AVAILABLE) throw e;
			return new JsonArray();
		}
	}

	/** Titre, auteur, licence et téléchargements de ces projets. Ceux que Modrinth ne montre pas dans sa recherche manquent à la réponse. */
	public static Map<String, Modrinth.Project> projects(Collection<String> ids) throws ServerException {
		Map<String, Modrinth.Project> found = new HashMap<>();
		List<String> all = List.copyOf(Set.copyOf(ids));
		for (int i = 0; i < all.size(); i += BATCH) {
			JsonArray facets = new JsonArray();
			facets.add(Modrinth.any("project_id:", all.subList(i, Math.min(all.size(), i + BATCH))));
			for (Modrinth.Project project : Modrinth.find("", facets, 0, BATCH).projects()) found.put(project.id(), project);
		}
		return found;
	}

	/** @param fresh faux si le fichier était déjà là */
	public record Received(Path file, boolean fresh) {
	}

	/**
	 * Télécharge ce fichier dans ce dossier et contrôle son empreinte. Un fichier déjà reçu, et intact, n'est pas repris.
	 * Son nom, donné par Modrinth, est contrôlé lui aussi.
	 */
	public static Received download(Published file, Path folder, Progress progress) throws ServerException {
		remote(file).check();
		progress.check();
		try {
			for (int i = 1;; i++) {
				Path target = folder.resolve(i == 1 ? file.file : file.file.substring(0, file.file.length() - 4) + " (" + i + ").jar");
				if (!Files.exists(target)) {
					Web.file(file.url, target, new Web.Hash("SHA-512", file.sha512), file.size, progress);
					return new Received(target, true);
				}
				if (Files.isRegularFile(target) && Files.size(target) == file.size && Web.hash(target, "SHA-512").equals(file.sha512)) return new Received(target, false);
			}
		} catch (IOException e) {
			throw e instanceof ServerException known ? known : new ServerException(Reason.FILES, folder.getFileName() + " : " + e, e);
		}
	}

	/** Le SHA-512 d'un fichier, comme l'emploie Modrinth. */
	public static String hash(Path file) throws IOException {
		return Web.hash(file, "SHA-512");
	}

	private static Modrinth.Remote remote(Published file) {
		return new Modrinth.Remote(file.file, file.url, file.size, file.sha512);
	}

	/** {@code null} si un détail est suspect ou manque : ce fichier-là n'existe pas pour Portcraft. */
	private static Published published(JsonObject version, JsonObject file) {
		JsonObject hashes = file.get("hashes") instanceof JsonObject object ? object : new JsonObject();
		String project = JarInfo.text(version, "project_id");
		String sha1 = JarInfo.lower(JarInfo.text(hashes, "sha1"));
		Published published = new Published(project, JarInfo.clean(JarInfo.text(version, "version_number"), JarInfo.MAX_NAME), Modrinth.texts(version, "loaders"),
				Modrinth.texts(version, "game_versions"), JarInfo.text(file, "filename"), JarInfo.text(file, "url"), Modrinth.number(file, "size"),
				sha1.matches("[0-9a-f]{40}") ? sha1 : "", JarInfo.lower(JarInfo.text(hashes, "sha512")));
		try {
			Modrinth.id(project);
			remote(published).check();
			return published;
		} catch (ServerException e) {
			return null;
		}
	}

	private static List<String> loaders(String loader) {
		return loader.equals("quilt") ? List.of("quilt", "fabric") : List.of(loader);
	}
}
