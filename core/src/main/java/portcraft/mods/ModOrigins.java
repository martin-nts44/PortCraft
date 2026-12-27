package portcraft.mods;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

/**
 * D'où viennent les mods de ce jeu, d'après ce que le lanceur a noté à côté : les numéros de CurseForge, sans rien demander à ce site. Ces
 * fichiers contiennent aussi des chemins et des noms : rien d'autre n'en est gardé. Lit des fichiers : hors du fil du jeu.
 */
public final class ModOrigins {
	private static final String DISABLED = ".disabled";
	private static final int MAX_CARDS = 2000;
	private static final int MAX_CARD = 64 * 1024;
	/** Celui d'un pack de 300 mods pèse 2 Mo. */
	private static final long MAX_INSTANCE = 32 * 1024 * 1024;
	private static final int SHA1 = 1;

	/**
	 * @param size 0 si le lanceur ne l'a pas notée
	 * @param sha1 vide si le lanceur ne l'a pas notée
	 */
	private record Note(Origin origin, long size, String sha1) {
	}

	/** Par nom de fichier, en minuscules. */
	private final Map<String, List<Note>> notes = new HashMap<>();

	private ModOrigins() {
	}

	/** Ce qui ne se lit pas est ignoré. */
	public static ModOrigins read(Path gameDirectory) {
		ModOrigins origins = new ModOrigins();
		origins.cards(gameDirectory.resolve("mods").resolve(".index"));
		origins.instance(gameDirectory.resolve("minecraftinstance.json"));
		origins.instance(gameDirectory.resolve("instance.json"));
		return origins;
	}

	/** Où trouver ce fichier, ou {@code null} si personne ne l'a noté, ou s'il a changé depuis. */
	public Origin of(Path jar, HashCache.Hashes hashes) {
		for (Note note : notes.getOrDefault(key(jar.getFileName().toString()), List.of())) {
			boolean same = !note.sha1.isEmpty() ? note.sha1.equalsIgnoreCase(hashes.sha1()) : note.size > 0 && note.size == hashes.size();
			if (same) return note.origin;
		}
		return null;
	}

	private static String key(String name) {
		String lower = name.toLowerCase(Locale.ROOT);
		return lower.endsWith(DISABLED) ? lower.substring(0, lower.length() - DISABLED.length()) : lower;
	}

	private void note(String file, long project, long number, String slug, long size, String sha1) {
		if (file.isEmpty() || project <= 0 || project > Integer.MAX_VALUE || number <= 0 || number > Integer.MAX_VALUE) return;
		Origin origin = new Origin((int) project, (int) number, Bounds.SLUG.matcher(slug).matches() ? slug : "");
		notes.computeIfAbsent(key(file), name -> new ArrayList<>()).add(new Note(origin, size, sha1));
	}

	// ---- Prism ----

	/** Une fiche par mod, dont le nom est celui de la page du mod. */
	private void cards(Path folder) {
		if (!Files.isDirectory(folder)) return;
		int read = 0;
		try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.pw.toml")) {
			for (Path file : files) {
				if (++read > MAX_CARDS) return;
				card(file);
			}
		} catch (IOException | DirectoryIteratorException e) {
			// Dossier illisible.
		}
	}

	private void card(Path file) {
		try {
			if (Files.size(file) > MAX_CARD) return;
			Map<String, String> values = toml(Files.readString(file));
			String name = file.getFileName().toString();
			String sha1 = values.getOrDefault("download/hash-format", "").equalsIgnoreCase("sha1") ? values.getOrDefault("download/hash", "") : "";
			note(values.getOrDefault("filename", ""), number(values.get("update.curseforge/project-id")), number(values.get("update.curseforge/file-id")),
					name.substring(0, name.length() - ".pw.toml".length()), 0, sha1);
		} catch (IOException | RuntimeException e) {
			// Une fiche abîmée n'empêche pas de lire les autres.
		}
	}

	/** Les valeurs simples de ce fichier, sous des noms comme « update.curseforge/file-id ». */
	private static Map<String, String> toml(String text) {
		Map<String, String> values = new HashMap<>();
		String table = "";
		for (String line : (Iterable<String>) text.lines().map(String::strip)::iterator) {
			if (line.startsWith("[") && line.endsWith("]")) {
				table = line.substring(1, line.length() - 1).strip() + "/";
				continue;
			}
			int equal = line.indexOf('=');
			if (equal <= 0 || line.startsWith("#")) continue;
			String value = line.substring(equal + 1).strip();
			char quote = value.isEmpty() ? 0 : value.charAt(0);
			int end = quote == '"' || quote == '\'' ? value.indexOf(quote, 1) : -1;
			values.putIfAbsent(table + line.substring(0, equal).strip(), end > 0 ? value.substring(1, end) : value);
		}
		return values;
	}

	private static long number(String text) {
		return text != null && text.matches("\\d{1,10}") ? Long.parseLong(text) : 0;
	}

	// ---- CurseForge et ATLauncher ----

	/** Le fichier peut être gros : les mods y sont lus un par un, et le reste passé sans être gardé. */
	private void instance(Path file) {
		try {
			if (!Files.isRegularFile(file) || Files.size(file) > MAX_INSTANCE) return;
			try (Reader text = Files.newBufferedReader(file); JsonReader in = new JsonReader(text)) {
				in.beginObject();
				while (in.hasNext()) {
					switch (in.nextName()) {
						case "installedAddons" -> each(in, this::curseForge);
						case "mods" -> each(in, this::atLauncher);
						case "launcher" -> launcher(in);
						default -> in.skipValue();
					}
				}
			}
		} catch (IOException | RuntimeException e) {
			// Écrit par un autre lanceur, ou abîmé : ce qui a déjà été lu reste bon.
		}
	}

	/** ATLauncher range ses mods sous « launcher ». */
	private void launcher(JsonReader in) throws IOException {
		if (in.peek() != JsonToken.BEGIN_OBJECT) {
			in.skipValue();
			return;
		}
		in.beginObject();
		while (in.hasNext()) {
			if (in.nextName().equals("mods")) each(in, this::atLauncher);
			else in.skipValue();
		}
		in.endObject();
	}

	private interface Entry {
		void read(JsonObject mod);
	}

	private static void each(JsonReader in, Entry entry) throws IOException {
		if (in.peek() != JsonToken.BEGIN_ARRAY) {
			in.skipValue();
			return;
		}
		in.beginArray();
		while (in.hasNext()) if (JsonParser.parseReader(in) instanceof JsonObject mod) entry.read(mod);
		in.endArray();
	}

	private void curseForge(JsonObject mod) {
		JsonObject file = object(mod, "installedFile");
		String name = text(mod, "fileNameOnDisk");
		if (name.isEmpty()) name = text(file, "fileName");
		note(name, number(mod, "addonID"), number(file, "id"), slug(text(mod, "webSiteURL")), number(file, "fileLength"), sha1(file, "type"));
	}

	private void atLauncher(JsonObject mod) {
		JsonObject file = first(mod, "curseForgeFile", "curseFile");
		JsonObject project = first(mod, "curseForgeProject", "curseMod");
		long projectId = Math.max(number(mod, "curseForgeProjectId"), number(mod, "curseModId"));
		long fileId = Math.max(number(mod, "curseForgeFileId"), number(mod, "curseFileId"));
		String slug = text(project, "slug");
		note(text(mod, "file"), projectId, fileId, slug.isEmpty() ? slug(text(object(project, "links"), "websiteUrl")) : slug, number(file, "fileLength"),
				sha1(file, "algo"));
	}

	private static JsonObject first(JsonObject mod, String name, String formerName) {
		JsonObject found = object(mod, name);
		return found.size() > 0 ? found : object(mod, formerName);
	}

	/** Les listes d'empreintes contiennent aussi des MD5. */
	private static String sha1(JsonObject file, String kind) {
		if (!(get(file, "hashes") instanceof JsonArray hashes)) return "";
		for (JsonElement each : hashes) {
			if (each instanceof JsonObject hash && number(hash, kind) == SHA1) return text(hash, "value");
		}
		return "";
	}

	/** La fin de l'adresse de la page. */
	private static String slug(String page) {
		String clean = page.replaceAll("[?#].*", "").replaceAll("/+$", "");
		return clean.substring(clean.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
	}

	/** D'anciennes versions de l'application CurseForge mettent une majuscule au début des noms. */
	private static JsonElement get(JsonObject json, String name) {
		JsonElement value = json.get(name);
		return value != null ? value : json.get(Character.toUpperCase(name.charAt(0)) + name.substring(1));
	}

	private static JsonObject object(JsonObject json, String name) {
		return get(json, name) instanceof JsonObject object ? object : new JsonObject();
	}

	private static String text(JsonObject json, String name) {
		return get(json, name) instanceof JsonPrimitive value && value.isString() ? value.getAsString() : "";
	}

	private static long number(JsonObject json, String name) {
		return get(json, name) instanceof JsonPrimitive value && value.isNumber() ? value.getAsLong() : 0;
	}
}
