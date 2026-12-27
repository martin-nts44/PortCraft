package portcraft.server;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Les plugins ou les mods rangés dans un dossier. Lit et déplace des fichiers : à appeler hors du fil du jeu. */
public final class Addons {
	private static final String JAR = ".jar";
	private static final String DISABLED = ".disabled";
	private static final String BIN = "portcraft-corbeille";
	private static final int MAX_TEXT = 64;
	/** Laissée libre sur le disque : le serveur en a besoin pour enregistrer son monde. */
	private static final long SPARE_ROOM = 64 * 1024 * 1024;

	/**
	 * Un fichier .jar du dossier.
	 *
	 * @param name son nom, ou celui du fichier s'il n'en dit rien
	 * @param version vide si elle est inconnue
	 * @param enabled faux s'il est mis de côté, avec un nom en « .jar.disabled »
	 */
	public record Addon(Path file, String id, String name, String version, String author, boolean enabled) {
	}

	private record Details(String id, String name, String version, String author) {
	}

	private Addons() {
	}

	/** Par ordre alphabétique. Vide si le dossier n'existe pas encore. */
	public static List<Addon> list(Path folder) throws ServerException {
		if (!Files.isDirectory(folder)) return List.of();
		boolean plugins = "plugins".equals(name(folder));
		List<Addon> all = new ArrayList<>();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
			for (Path file : files) {
				if (base(name(file)) != null && Files.isRegularFile(file)) all.add(describe(file, plugins));
			}
		} catch (DirectoryIteratorException e) {
			throw failure(folder, e.getCause());
		} catch (IOException e) {
			throw failure(folder, e);
		}
		all.sort(Comparator.comparing(Addon::name, String.CASE_INSENSITIVE_ORDER).thenComparing(addon -> name(addon.file())));
		return List.copyOf(all);
	}

	/** Copie un fichier choisi par le joueur. Refuse ce qui n'est ni un plugin ni un mod. Renvoie le fichier copié. */
	public static Addon add(Path jar, Path folder, boolean plugin) throws ServerException {
		check(jar, plugin);
		Path target = folder.resolve(base(name(jar)) + JAR);
		Path partial = null;
		try {
			Files.createDirectories(folder);
			boolean replaces = Files.exists(target);
			if (replaces && Files.isSameFile(jar, target)) return describe(target, plugin);
			if (Files.getFileStore(folder).getUsableSpace() < Files.size(jar) + SPARE_ROOM) {
				throw new ServerException(ServerException.Reason.DISK_FULL, name(jar));
			}
			// Pas en « .jar » : un serveur qui démarre pendant la copie ne doit pas charger la moitié d'un fichier.
			partial = Files.createTempFile(folder, "portcraft-", ".part");
			Files.copy(jar, partial, StandardCopyOption.REPLACE_EXISTING);
			if (replaces) discard(target);
			Files.move(partial, target);
			return describe(target, plugin);
		} catch (IOException e) {
			throw failure(target, e);
		} finally {
			deleteQuietly(partial);
		}
	}

	public static void enable(Addon addon, boolean enabled) throws ServerException {
		Path file = addon.file();
		String name = name(file);
		boolean now = !name.toLowerCase(Locale.ROOT).endsWith(DISABLED);
		if (now == enabled) return;
		Path target = file.resolveSibling(enabled ? name.substring(0, name.length() - DISABLED.length()) : name + DISABLED);
		try {
			Files.move(file, target);
		} catch (FileAlreadyExistsException e) {
			throw failure(target, e);
		} catch (IOException e) {
			throw failure(file, e);
		}
	}

	/** Déplace le fichier dans un sous-dossier « portcraft-corbeille » à côté du dossier : rien n'est effacé pour de bon. */
	public static void remove(Addon addon) throws ServerException {
		try {
			discard(addon.file());
		} catch (IOException e) {
			throw failure(addon.file(), e);
		}
	}

	static boolean isPlugin(Jar jar) {
		return jar.has("plugin.yml") || jar.has("paper-plugin.yml");
	}

	static boolean isMod(Jar jar) {
		return jar.has("fabric.mod.json") || jar.has("quilt.mod.json") || jar.has("META-INF/neoforge.mods.toml") || jar.has("META-INF/mods.toml")
				// Une bibliothèque pour mods NeoForge, comme Kotlin for Forge, se range aussi dans « mods » mais n'a pas de fiche.
				|| !jar.manifest("FMLModType").isEmpty();
	}

	private static void check(Path file, boolean plugin) throws ServerException {
		String name = name(file);
		if (!Files.isRegularFile(file)) throw new ServerException(ServerException.Reason.FILES, name + " est introuvable");
		if (!name.toLowerCase(Locale.ROOT).endsWith(JAR)) throw new ServerException(ServerException.Reason.OTHER_JAR, name + " n'est pas un fichier .jar");
		try (Jar jar = Jar.open(file)) {
			if (jar != null && (plugin ? isPlugin(jar) : isMod(jar))) return;
			String what = jar == null ? " n'est pas un vrai fichier .jar"
					: isPlugin(jar) ? " est un plugin, pas un mod"
					: isMod(jar) ? " est un mod, pas un plugin"
					: jar.has("velocity-plugin.json") || jar.has("bungee.yml") ? " est un plugin pour Velocity ou BungeeCord, pas pour un serveur"
					: " n'est ni un plugin ni un mod";
			throw new ServerException(ServerException.Reason.OTHER_JAR, name + what);
		}
	}

	/** @param plugin quelle fiche lire en premier, pour un fichier qui est à la fois plugin et mod */
	private static Addon describe(Path file, boolean plugin) {
		String base = base(name(file));
		Details details = null;
		try (Jar jar = Jar.open(file)) {
			if (jar != null) {
				details = plugin ? plugin(jar) : mod(jar);
				if (details == null) details = plugin ? mod(jar) : plugin(jar);
			}
		} catch (ServerException | RuntimeException e) {
			// Illisible, ou fiche mal écrite : il reste dans la liste sous le nom du fichier, pour que le joueur puisse le retirer.
			details = null;
		}
		if (details == null) details = new Details("", "", "", "");
		String id = details.id.isEmpty() ? base : details.id;
		String name = !details.name.isEmpty() ? details.name : id;
		return new Addon(file, id, name, details.version, details.author, !name(file).toLowerCase(Locale.ROOT).endsWith(DISABLED));
	}

	/** {@code null} si ce n'est pas un plugin. */
	private static Details plugin(Jar jar) {
		// Paper lit d'abord paper-plugin.yml quand les deux sont là.
		String text = jar.has("paper-plugin.yml") ? jar.text("paper-plugin.yml") : jar.text("plugin.yml");
		if (text == null) return null;
		Map<String, String> keys = SimpleKeys.yaml(text);
		String name = clean(keys.get("name"));
		return new Details(name, name, clean(keys.get("version")), clean(keys.getOrDefault("author", keys.get("authors"))));
	}

	/** {@code null} si ce n'est pas un mod. */
	private static Details mod(Jar jar) {
		String fabric = jar.text("fabric.mod.json");
		if (fabric != null) {
			JsonObject json = JsonParser.parseString(fabric).getAsJsonObject();
			return new Details(text(json.get("id")), text(json.get("name")), text(json.get("version")), names(json.get("authors")));
		}
		String quilt = jar.text("quilt.mod.json");
		if (quilt != null) {
			JsonObject json = JsonParser.parseString(quilt).getAsJsonObject().getAsJsonObject("quilt_loader");
			JsonObject about = json.has("metadata") ? json.getAsJsonObject("metadata") : new JsonObject();
			String authors = about.get("contributors") instanceof JsonObject people ? clean(String.join(", ", people.keySet())) : "";
			return new Details(text(json.get("id")), text(about.get("name")), text(json.get("version")), authors);
		}
		String toml = jar.has("META-INF/neoforge.mods.toml") ? jar.text("META-INF/neoforge.mods.toml") : jar.text("META-INF/mods.toml");
		if (toml == null) return null;
		Map<String, String> keys = SimpleKeys.firstMod(toml);
		String version = keys.getOrDefault("version", "").replace("${file.jarVersion}", jar.manifest("Implementation-Version"));
		return new Details(clean(keys.get("modId")), clean(keys.get("displayName")), clean(version), clean(keys.get("authors")));
	}

	private static String text(JsonElement value) {
		return value != null && value.isJsonPrimitive() ? clean(value.getAsString()) : "";
	}

	/** Dans fabric.mod.json, un auteur est un nom, ou un objet qui en contient un. */
	private static String names(JsonElement authors) {
		if (authors == null || !authors.isJsonArray()) return "";
		List<String> all = new ArrayList<>();
		for (JsonElement author : authors.getAsJsonArray()) {
			String name = text(author instanceof JsonObject person ? person.get("name") : author);
			if (!name.isEmpty()) all.add(name);
			if (all.size() == MAX_TEXT) break;
		}
		return clean(String.join(", ", all));
	}

	/** Ces textes viennent d'inconnus et finissent à l'écran : ni couleurs, ni retours à la ligne, ni longueur sans fin. */
	private static String clean(String raw) {
		// Un « ${version} » oublié par l'auteur n'apprend rien au joueur.
		if (raw == null || raw.contains("${")) return "";
		String text = raw.replaceAll("\\s+", " ").replaceAll("§[0-9a-fk-orxA-FK-ORX]?|\\p{C}", "").strip();
		return text.codePointCount(0, text.length()) <= MAX_TEXT ? text : text.substring(0, text.offsetByCodePoints(0, MAX_TEXT - 1)).strip() + "…";
	}

	private static String name(Path file) {
		return file.getFileName().toString();
	}

	/** Le nom sans « .jar » ni « .jar.disabled », ou {@code null} si ce n'est ni l'un ni l'autre. */
	private static String base(String name) {
		// Sans copie en minuscules : « İ » y prend deux caractères et décalerait tout.
		int length = ends(name, name.length(), DISABLED) ? name.length() - DISABLED.length() : name.length();
		return ends(name, length, JAR) && length > JAR.length() ? name.substring(0, length - JAR.length()) : null;
	}

	private static boolean ends(String name, int length, String end) {
		return name.regionMatches(true, length - end.length(), end, 0, end.length());
	}

	/** Met un fichier à la corbeille, sans jamais écraser ce qui s'y trouve déjà. */
	private static void discard(Path file) throws IOException {
		Path folder = file.toAbsolutePath().getParent();
		Path bin = Files.createDirectories(folder.resolveSibling(BIN));
		String name = name(file);
		int dot = base(name).length();
		for (int copy = 1;; copy++) {
			Path target = bin.resolve(copy == 1 ? name : name.substring(0, dot) + " (" + copy + ")" + name.substring(dot));
			if (Files.exists(target)) continue;
			try {
				Files.move(file, target);
				return;
			} catch (FileAlreadyExistsException e) {
				// Apparu entre-temps : essayer le nom suivant.
			}
		}
	}

	private static void deleteQuietly(Path partial) {
		if (partial == null) return;
		try {
			Files.deleteIfExists(partial);
		} catch (IOException e) {
			// Un fichier temporaire de trop ne gêne pas le serveur.
		}
	}

	private static ServerException failure(Path file, IOException e) {
		if (e instanceof ServerException known) return known;
		String why = e instanceof NoSuchFileException ? " n'est plus là"
				: e instanceof FileAlreadyExistsException ? " existe déjà"
				// Sous Windows, un serveur en marche garde ses .jar ouverts, et personne ne peut alors les déplacer.
				: " est protégé, ou utilisé par un serveur en marche : arrête-le d'abord";
		return new ServerException(ServerException.Reason.FILES, name(file) + why, e);
	}
}
