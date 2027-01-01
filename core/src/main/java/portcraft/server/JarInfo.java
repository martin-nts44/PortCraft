package portcraft.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * Ce qu'un plugin ou un mod dit de lui-même : de quoi le reconnaître et savoir ce qu'il lui faut. Lu sans rien exécuter.
 *
 * @param id vide si le fichier n'en dit rien
 * @param names tous les noms sous lesquels un autre peut le demander, en minuscules
 * @param depends les noms de ce qui lui est indispensable
 * @param library vrai pour ce qui n'est pas un mod mais que des mods emploient
 */
record JarInfo(String id, String name, Set<String> names, Set<String> depends, Side side, boolean library) {
	enum Side {
		/** Le serveur ne le chargerait pas. */
		CLIENT,
		/** Des indices le disent réservé au joueur, sans certitude. */
		MAYBE_CLIENT,
		SERVER,
		ANY
	}

	static final JarInfo NOTHING = new JarInfo("", "", Set.of(), Set.of(), Side.ANY, false);
	static final int MAX_NAME = 80;
	/** NeoForge démarre ceci avant tout le reste, même sur un serveur, qui n'a pourtant pas de quoi dessiner. */
	private static final String GRAPHICS = "META-INF/services/net.neoforged.neoforgespi.earlywindow.GraphicsBootstrapper";
	/** Le jeu et le chargeur sont toujours là : ce ne sont pas des mods à trouver. */
	private static final Set<String> PLATFORM = Set.of("minecraft", "neoforge", "forge", "java", "fabricloader", "quilt_loader");

	/** Les .jar de ce dossier, par ordre alphabétique. Vide s'il n'existe pas encore. */
	static List<Path> jars(Path folder, boolean disabledToo) throws ServerException {
		if (!Files.isDirectory(folder)) return List.of();
		try (Stream<Path> files = Files.list(folder)) {
			return files.filter(file -> {
				String name = lower(file.getFileName().toString());
				return name.endsWith(".jar") || disabledToo && name.endsWith(".jar.disabled");
			}).filter(Files::isRegularFile).sorted().toList();
		} catch (IOException e) {
			throw new ServerException(ServerException.Reason.FILES, folder.getFileName() + " : " + e, e);
		}
	}

	/** {@link #NOTHING} si ce fichier n'est pas un plugin, ou ne se lit pas. */
	static JarInfo plugin(Path file) {
		try (Jar jar = Jar.open(file)) {
			if (jar == null) return NOTHING;
			// Paper préfère sa propre fiche quand le plugin a les deux.
			String paper = jar.text("paper-plugin.yml");
			String text = paper != null ? paper : jar.text("plugin.yml");
			if (text == null) return NOTHING;
			Map<String, List<String>> keys = yaml(text);
			String name = first(keys, "name");
			Set<String> depends = new LinkedHashSet<>(keys.getOrDefault("depend", List.of()));
			for (String key : keys.keySet()) {
				String[] parts = key.split("/");
				if (parts.length == 3 && key.startsWith("dependencies/server/") && !"false".equals(first(keys, key + "/required"))) depends.add(parts[2]);
			}
			return info(name, name, keys.getOrDefault("provides", List.of()), depends, Side.ANY, false);
		} catch (ServerException e) {
			return NOTHING;
		}
	}

	/** {@link #NOTHING} si ce fichier n'est ni un mod ni une bibliothèque, ou ne se lit pas. */
	static JarInfo mod(Path file) {
		try (Jar jar = Jar.open(file)) {
			if (jar == null) return NOTHING;
			String fabric = jar.text("fabric.mod.json");
			if (fabric != null) return fabric(fabric);
			String type = jar.manifest("FMLModType");
			boolean library = !type.isEmpty() && !type.equalsIgnoreCase("MOD");
			String toml = jar.text("META-INF/neoforge.mods.toml");
			if (toml == null) toml = jar.text("META-INF/mods.toml");
			if (toml != null) return forge(toml, library, jar.has(GRAPHICS));
			// Un fichier qui ne fait qu'en contenir d'autres sert à leur livraison.
			if (!library && !jar.has("META-INF/jarjar/metadata.json")) return NOTHING;
			return new JarInfo("", "", Set.of(), Set.of(), jar.has(GRAPHICS) ? Side.MAYBE_CLIENT : Side.ANY, true);
		} catch (ServerException e) {
			return NOTHING;
		}
	}

	/** Vrai si les deux fichiers sont le même plugin ou le même mod, quelle que soit la version. */
	boolean same(JarInfo other) {
		return !id.isEmpty() && id.equalsIgnoreCase(other.id);
	}

	private static JarInfo info(String id, String name, List<String> others, Set<String> depends, Side side, boolean library) {
		Set<String> names = new LinkedHashSet<>();
		if (!id.isEmpty()) names.add(lower(id));
		for (String other : others) names.add(lower(other));
		Set<String> cleaned = new LinkedHashSet<>();
		for (String depend : depends) {
			String clean = clean(depend, MAX_NAME);
			if (!clean.isEmpty() && !PLATFORM.contains(lower(clean))) cleaned.add(clean);
		}
		return new JarInfo(clean(id, MAX_NAME), clean(name, MAX_NAME), names, cleaned, side, library);
	}

	private static JarInfo fabric(String text) {
		try {
			JsonObject json = JsonParser.parseString(text).getAsJsonObject();
			List<String> provides = new ArrayList<>();
			if (json.get("provides") instanceof JsonArray array) for (JsonElement each : array) provides.add(each.getAsString());
			Set<String> depends = json.get("depends") instanceof JsonObject object ? object.keySet() : Set.of();
			Side side = switch (text(json, "environment")) {
				case "client" -> Side.CLIENT;
				case "server" -> Side.SERVER;
				default -> Side.ANY;
			};
			return info(text(json, "id"), text(json, "name"), provides, depends, side, false);
		} catch (RuntimeException e) {
			// Le chargeur du jeu s'en plaindra mieux que nous.
			return NOTHING;
		}
	}

	/** @param graphics vrai s'il prépare l'affichage avant même que le jeu démarre */
	private static JarInfo forge(String text, boolean library, boolean graphics) {
		String name = "";
		List<String> ids = new ArrayList<>();
		Set<String> depends = new LinkedHashSet<>();
		boolean client = false;
		int platform = 0;
		int platformForClient = 0;
		for (Map<String, String> table : toml(text)) {
			String header = table.get("");
			String id = table.getOrDefault("modId", "");
			if (header.isEmpty()) client = table.getOrDefault("clientSideOnly", "").equals("true");
			else if (header.equals("mods") && !id.isEmpty()) {
				if (ids.isEmpty()) name = table.getOrDefault("displayName", "");
				ids.add(id);
			} else if (header.startsWith("dependencies") && !id.isEmpty()) {
				boolean forClient = table.getOrDefault("side", "").equalsIgnoreCase("CLIENT");
				boolean required = table.containsKey("type") ? table.get("type").equalsIgnoreCase("required") : !table.getOrDefault("mandatory", "").equals("false");
				if (PLATFORM.contains(lower(id))) {
					platform++;
					if (forClient) platformForClient++;
				} else if (required && !forClient) depends.add(id);
			}
		}
		// Un mod qui n'a besoin du jeu que chez le joueur n'est sans doute fait que pour lui.
		boolean forPlayer = platform > 0 && platform == platformForClient;
		// Les deux à la fois : Sodium, par exemple, arrête le serveur dès son démarrage.
		Side side = client || forPlayer && graphics ? Side.CLIENT : forPlayer || graphics ? Side.MAYBE_CLIENT : Side.ANY;
		return info(ids.isEmpty() ? "" : ids.getFirst(), name, ids, depends, side, library);
	}

	/**
	 * Les valeurs d'un fichier YAML simple, sous des noms comme « dependencies/server/WorldEdit/required ». Ce n'est pas un vrai
	 * analyseur : il suffit aux fiches de plugins et à leurs réglages.
	 */
	static Map<String, List<String>> yaml(String text) {
		Map<String, List<String>> all = new LinkedHashMap<>();
		Deque<Integer> indents = new ArrayDeque<>();
		Deque<String> paths = new ArrayDeque<>();
		List<String> open = null;
		for (String line : (Iterable<String>) text.lines()::iterator) {
			String content = withoutComment(line).strip();
			if (content.isEmpty()) continue;
			if (open != null) {
				// La suite d'une liste entre crochets.
				if (list(content, open)) open = null;
				continue;
			}
			int indent = line.length() - line.stripLeading().length();
			boolean item = content.startsWith("- ");
			// Une liste peut être alignée sur sa clé, une clé non.
			while (!indents.isEmpty() && (item ? indents.peek() > indent : indents.peek() >= indent)) {
				indents.pop();
				paths.pop();
			}
			if (item) {
				if (!paths.isEmpty()) all.get(paths.peek()).add(unquoted(content.substring(2)));
				continue;
			}
			int colon = content.indexOf(':');
			if (colon <= 0) continue;
			String path = (paths.isEmpty() ? "" : paths.peek() + "/") + unquoted(content.substring(0, colon));
			String value = content.substring(colon + 1).strip();
			List<String> values = new ArrayList<>();
			if (value.startsWith("[")) open = list(value.substring(1), values) ? null : values;
			else if (!value.isEmpty()) values.add(unquoted(value));
			all.put(path, values);
			indents.push(indent);
			paths.push(path);
		}
		return all;
	}

	/** Renvoie vrai quand la liste est finie. */
	private static boolean list(String text, List<String> values) {
		int end = text.indexOf(']');
		for (String part : (end < 0 ? text : text.substring(0, end)).split(",")) {
			String value = unquoted(part);
			if (!value.isEmpty()) values.add(value);
		}
		return end >= 0;
	}

	/** Les tableaux d'un fichier TOML simple, dans l'ordre ; leur titre est sous la clé vide. */
	static List<Map<String, String>> toml(String text) {
		List<Map<String, String>> all = new ArrayList<>();
		all.add(new HashMap<>(Map.of("", "")));
		String closing = null;
		for (String line : (Iterable<String>) text.lines()::iterator) {
			if (closing != null) {
				// Une description sur plusieurs lignes peut contenir de fausses clés.
				if (line.contains(closing)) closing = null;
				continue;
			}
			String content = withoutComment(line).strip();
			if (content.startsWith("[")) {
				all.add(new HashMap<>(Map.of("", content.replaceAll("[\\[\\]\"'\\s]", ""))));
				continue;
			}
			int equal = content.indexOf('=');
			if (equal <= 0) continue;
			String value = content.substring(equal + 1).strip();
			for (String mark : List.of("\"\"\"", "'''")) if (value.startsWith(mark) && value.indexOf(mark, 3) < 0) closing = mark;
			if (closing == null) all.getLast().put(unquoted(content.substring(0, equal)), unquoted(value));
		}
		return all;
	}

	private static String withoutComment(String line) {
		char quote = 0;
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (quote != 0) {
				if (c == quote) quote = 0;
			} else if (c == '#' && (i == 0 || Character.isWhitespace(line.charAt(i - 1)))) return line.substring(0, i);
			// Une apostrophe au milieu d'un mot n'ouvre rien.
			else if ((c == '"' || c == '\'') && (i == 0 || !Character.isLetterOrDigit(line.charAt(i - 1)))) quote = c;
		}
		return line;
	}

	private static String unquoted(String raw) {
		String text = raw.strip();
		boolean quoted = text.length() >= 2 && (text.charAt(0) == '"' || text.charAt(0) == '\'') && text.charAt(text.length() - 1) == text.charAt(0);
		return quoted ? text.substring(1, text.length() - 1) : text;
	}

	private static String first(Map<String, List<String>> keys, String key) {
		List<String> values = keys.getOrDefault(key, List.of());
		return values.isEmpty() ? "" : values.getFirst();
	}

	/** Un texte de ce JSON, ou un texte vide. */
	static String text(JsonObject json, String key) {
		return json.get(key) instanceof JsonPrimitive value && value.isString() ? value.getAsString() : "";
	}

	static String lower(String text) {
		return text.toLowerCase(Locale.ROOT);
	}

	/** Un texte venu d'ailleurs, sans couleur, retour à la ligne ni caractère invisible qui tromperait l'affichage. */
	static String clean(String text, int most) {
		String clean = text.replaceAll("\\s+", " ").replaceAll("§[0-9A-FK-ORa-fk-orXx]?|\\p{C}", "").strip();
		if (clean.codePointCount(0, clean.length()) <= most) return clean;
		return clean.substring(0, clean.offsetByCodePoints(0, most - 1)).stripTrailing() + "…";
	}
}
