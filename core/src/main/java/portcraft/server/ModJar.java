package portcraft.server;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import portcraft.server.Ranges.Match;

/**
 * Ce qu'un fichier de mod annonce à son chargeur : de quoi prévoir si le jeu démarrera avec lui. Lu sans rien exécuter.
 *
 * @param mods les mods qu'il apporte lui-même, le principal d'abord, avec leur version ; vide si ce chargeur ne le lirait pas
 * @param inside tout ce qui est là grâce à lui : ces mods, leurs autres noms, et ceux qu'il contient. Une version peut être vide
 */
public record ModJar(String name, Map<String, String> mods, Map<String, String> inside, List<Need> needs) {
	/** Ce qu'un mod exige d'un autre : le jeu ne démarre pas si ce n'est pas respecté. */
	public enum Kind { REQUIRED, OPTIONAL, FORBIDDEN }

	/**
	 * @param by le mod qui l'exige
	 * @param versions les versions concernées : une seule de ces conditions suffit. Vide : toutes
	 * @param fabric vrai si elles suivent les règles de Fabric, faux pour celles de NeoForge et de Forge
	 */
	public record Need(String by, Kind kind, String id, List<String> versions, boolean fabric) {
		/**
		 * Vrai si le jeu refuserait de démarrer à cause de cela. Dans le doute, faux.
		 *
		 * @param version celle qui est là, vide si elle est inconnue, ou {@code null} si ce mod manque
		 */
		public boolean broken(String version) {
			if (version == null) return kind == Kind.REQUIRED;
			Match match = versions.isEmpty() ? Match.YES : Match.NO;
			for (String each : versions) match = match.or(fabric ? Ranges.fabric(each, version) : Ranges.maven(each, version));
			return kind == Kind.FORBIDDEN ? match == Match.YES : match == Match.NO;
		}
	}

	private static final ModJar NOTHING = new ModJar("", Map.of(), Map.of(), List.of());
	private static final String FABRIC = "fabric.mod.json";
	private static final String NEOFORGE = "META-INF/neoforge.mods.toml";
	private static final String FORGE = "META-INF/mods.toml";
	private static final String MANIFEST = "META-INF/MANIFEST.MF";
	private static final Pattern INLINE = Pattern.compile("\\{\\s*modId\\s*=\\s*[\"']([A-Za-z0-9_]{1,64})[\"']\\s*,\\s*version\\s*=\\s*[\"']([^\"'\\n]{0,80})[\"']");
	private static final int MAX_TEXT = 256 * 1024;
	private static final int MAX_VERSION = 40;
	private static final int MAX_DEPTH = 4;
	private static final int MAX_INSIDE = 1000;

	/** @param loader « fabric », « quilt », « neoforge » ou « forge » : un même fichier peut servir à plusieurs, avec des fiches différentes */
	public static ModJar read(Path file, String loader) {
		boolean fabric = loader.equals("fabric") || loader.equals("quilt");
		try (Jar jar = Jar.open(file)) {
			if (jar == null) return NOTHING;
			String name = fabric ? FABRIC : loader.equals("neoforge") ? NEOFORGE : FORGE;
			Sheet sheet = fabric ? fabric(jar.text(name)) : forge(jar.text(name), jar.manifest("Implementation-Version"));
			Map<String, String> inside = new LinkedHashMap<>(sheet.names);
			for (String nested : fabric ? sheet.nested : jarJar(jar.text("META-INF/jarjar/metadata.json"))) {
				try (InputStream in = jar.stream(nested)) {
					if (in != null) nested(in, name, 1, inside);
				} catch (IOException | IllegalArgumentException e) {
					// Un morceau illisible n'empêche pas de lire les autres.
				}
			}
			return new ModJar(sheet.name.isEmpty() ? String.join(", ", sheet.mods.keySet()) : sheet.name, sheet.mods, inside, List.copyOf(sheet.needs));
		} catch (IOException | RuntimeException e) {
			// Abîmé, ou fiche mal écrite : le chargeur du jeu s'en plaindra mieux que nous.
			return NOTHING;
		}
	}

	/** Le chargeur pour lequel ce fichier est fait, ou {@code null} s'il ne le dit pas ou s'il en accepte plusieurs. */
	public static String loader(Path file) {
		try (Jar jar = Jar.open(file)) {
			if (jar == null) return null;
			boolean fabric = jar.has(FABRIC) || jar.has("quilt.mod.json");
			boolean neoforge = jar.has(NEOFORGE);
			if (jar.has(FORGE)) return fabric || neoforge ? null : "forge";
			return fabric == neoforge ? null : fabric ? "fabric" : "neoforge";
		} catch (ServerException e) {
			return null;
		}
	}

	/** Vrai si ce fichier est une archive complète : sa table des matières est écrite à la fin. */
	public static boolean isComplete(Path file) {
		try (Jar jar = Jar.open(file)) {
			return jar != null;
		} catch (ServerException e) {
			return false;
		}
	}

	/** Vrai si ce fichier apporte ce mod, directement ou parce qu'il le contient. */
	public boolean has(String id) {
		return inside.containsKey(JarInfo.lower(id));
	}

	/** Vrai si ce mod y est, mais que sa version n'est pas écrite. */
	public boolean hidesVersion(String id) {
		return "".equals(inside.get(JarInfo.lower(id)));
	}

	/** Vrai si ce mod y est, dans cette version. La version annoncée ailleurs peut avoir été raccourcie. */
	public boolean has(String id, String version) {
		String here = inside.getOrDefault(JarInfo.lower(id), "");
		return !here.isEmpty() && (here.equals(version) || JarInfo.clean(here, MAX_VERSION).equals(version));
	}

	private record Sheet(String name, Map<String, String> mods, Map<String, String> names, List<Need> needs, List<String> nested) {
		Sheet() {
			this("", new LinkedHashMap<>(), new LinkedHashMap<>(), new ArrayList<>(), new ArrayList<>());
		}
	}

	private static Sheet fabric(String text) {
		if (text == null) return new Sheet();
		JsonObject json = JsonParser.parseString(text).getAsJsonObject();
		String id = JarInfo.lower(JarInfo.text(json, "id"));
		String version = known(JarInfo.text(json, "version"));
		if (id.isEmpty()) return new Sheet();
		Sheet sheet = new Sheet(JarInfo.clean(JarInfo.text(json, "name"), JarInfo.MAX_NAME), new LinkedHashMap<>(), new LinkedHashMap<>(), new ArrayList<>(),
				new ArrayList<>());
		sheet.mods.put(id, version);
		sheet.names.put(id, version);
		if (json.get("provides") instanceof JsonArray others) for (String other : texts(others)) sheet.names.putIfAbsent(JarInfo.lower(other), version);
		needs(json.get("depends"), id, Kind.REQUIRED, sheet.needs);
		needs(json.get("breaks"), id, Kind.FORBIDDEN, sheet.needs);
		if (json.get("jars") instanceof JsonArray jars) {
			for (JsonElement jar : jars) if (jar instanceof JsonObject object) sheet.nested.add(JarInfo.text(object, "file"));
		}
		return sheet;
	}

	private static void needs(JsonElement json, String by, Kind kind, List<Need> needs) {
		if (!(json instanceof JsonObject object)) return;
		for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
			List<String> versions = entry.getValue() instanceof JsonArray array ? texts(array) : texts(array(entry.getValue()));
			needs.add(new Need(by, kind, JarInfo.lower(entry.getKey()), versions, true));
		}
	}

	private static Sheet forge(String text, String jarVersion) {
		Sheet sheet = new Sheet();
		if (text == null) return sheet;
		String name = "";
		for (Map<String, String> table : JarInfo.toml(text)) {
			String header = table.get("");
			String id = JarInfo.lower(table.getOrDefault("modId", ""));
			if (id.isEmpty()) continue;
			if (header.equals("mods")) {
				if (sheet.mods.isEmpty()) name = JarInfo.clean(table.getOrDefault("displayName", ""), JarInfo.MAX_NAME);
				sheet.mods.put(id, known(table.getOrDefault("version", "").replace("${file.jarVersion}", jarVersion)));
			} else if (header.startsWith("dependencies.")) {
				// Ce qui ne vaut que pour un serveur séparé ne gêne pas le jeu.
				if (table.getOrDefault("side", "").equalsIgnoreCase("SERVER")) continue;
				String type = JarInfo.lower(table.getOrDefault("type", table.getOrDefault("mandatory", "").equals("false") ? "optional" : "required"));
				Kind kind = switch (type) {
					case "required" -> Kind.REQUIRED;
					case "optional" -> Kind.OPTIONAL;
					case "incompatible" -> Kind.FORBIDDEN;
					default -> null;
				};
				String range = table.getOrDefault("versionRange", "");
				if (kind != null) sheet.needs.add(new Need(JarInfo.lower(header.substring("dependencies.".length())), kind, id, range.isEmpty() ? List.of() : List.of(range), false));
			}
		}
		// Quelques auteurs écrivent leurs mods sur une seule ligne, entre accolades.
		Matcher inline = INLINE.matcher(sheet.mods.isEmpty() ? text : "");
		while (inline.find()) sheet.mods.putIfAbsent(JarInfo.lower(inline.group(1)), known(inline.group(2).replace("${file.jarVersion}", jarVersion)));
		sheet.names.putAll(sheet.mods);
		return new Sheet(name, sheet.mods, sheet.names, sheet.needs, sheet.nested);
	}

	/**
	 * Un jar dans un autre, lu au fil de l'eau : rien n'est écrit sur le disque ni gardé en mémoire.
	 *
	 * @param wanted le nom de la fiche que ce chargeur lit
	 */
	private static void nested(InputStream in, String wanted, int depth, Map<String, String> inside) throws IOException {
		ZipInputStream zip = new ZipInputStream(in);
		String sheet = null;
		String manifest = null;
		for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
			String name = entry.getName();
			if (name.equals(wanted)) sheet = text(zip);
			else if (name.equals(MANIFEST)) manifest = text(zip);
			else if (name.startsWith("META-INF/") && name.endsWith(".jar") && depth < MAX_DEPTH) nested(zip, wanted, depth + 1, inside);
		}
		if (sheet == null || inside.size() >= MAX_INSIDE) return;
		try {
			(wanted.equals(FABRIC) ? fabric(sheet) : forge(sheet, Jar.parse(manifest).getOrDefault("Implementation-Version", ""))).names.forEach(inside::putIfAbsent);
		} catch (RuntimeException e) {
			// Une fiche mal écrite : ce morceau-là reste inconnu.
		}
	}

	private static String text(InputStream in) throws IOException {
		return new String(in.readNBytes(MAX_TEXT), StandardCharsets.UTF_8);
	}

	private static List<String> jarJar(String text) {
		List<String> paths = new ArrayList<>();
		if (text != null && JsonParser.parseString(text) instanceof JsonObject json && json.get("jars") instanceof JsonArray jars) {
			for (JsonElement jar : jars) if (jar instanceof JsonObject object) paths.add(JarInfo.text(object, "path"));
		}
		return paths;
	}

	/** Un « ${version} » que l'auteur a oublié de remplacer n'apprend rien. */
	private static String known(String version) {
		return version.contains("${") ? "" : version.strip();
	}

	private static List<String> texts(JsonArray array) {
		List<String> all = new ArrayList<>();
		for (JsonElement element : array) if (element instanceof JsonPrimitive value && value.isString()) all.add(value.getAsString());
		return all;
	}

	private static JsonArray array(JsonElement one) {
		JsonArray array = new JsonArray();
		array.add(one);
		return array;
	}
}
