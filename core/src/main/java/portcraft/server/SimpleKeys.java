package portcraft.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Les clés simples d'un plugin.yml ou d'un mods.toml. Ce ne sont pas de vrais analyseurs : tout le reste du fichier est ignoré. */
final class SimpleKeys {
	/** Au-delà, une liste d'auteurs ne serait de toute façon plus montrée. */
	private static final int LONG_ENOUGH = 200;

	private SimpleKeys() {
	}

	/** Les clés du premier niveau. Une liste devient « a, b ». */
	static Map<String, String> yaml(String text) {
		Map<String, String> keys = new HashMap<>();
		String list = null;
		for (String line : (Iterable<String>) text.lines()::iterator) {
			String content = line.strip();
			if (content.isEmpty() || content.startsWith("#")) continue;
			if (list != null && content.startsWith("- ")) {
				keys.merge(list, value(content.substring(2)), (all, one) -> all.length() > LONG_ENOUGH ? all : all + ", " + one);
				continue;
			}
			list = null;
			int colon = line.indexOf(':');
			boolean nested = Character.isWhitespace(line.charAt(0));
			if (nested || colon <= 0 || colon + 1 < line.length() && !Character.isWhitespace(line.charAt(colon + 1))) continue;
			String key = value(line.substring(0, colon));
			String value = value(line.substring(colon + 1));
			if (value.isEmpty()) list = key;
			else keys.putIfAbsent(key, value);
		}
		return keys;
	}

	/** Les clés du premier {@code [[mods]]} : un fichier peut en décrire plusieurs, le premier est le principal. */
	static Map<String, String> firstMod(String toml) {
		Map<String, String> keys = new HashMap<>();
		boolean inMod = false;
		String closing = null;
		for (String line : (Iterable<String>) toml.lines()::iterator) {
			if (closing != null) {
				// Une description sur plusieurs lignes peut contenir de fausses clés.
				if (line.contains(closing)) closing = null;
				continue;
			}
			String content = line.strip();
			if (content.startsWith("[")) {
				if (inMod) break;
				inMod = content.replace(" ", "").startsWith("[[mods]]");
				continue;
			}
			int equal = content.indexOf('=');
			if (equal <= 0 || content.startsWith("#")) continue;
			String value = content.substring(equal + 1).strip();
			closing = unclosed(value);
			if (inMod && closing == null) keys.putIfAbsent(value(content.substring(0, equal)), value(value));
		}
		return keys;
	}

	private static String unclosed(String value) {
		for (String mark : List.of("\"\"\"", "'''")) {
			if (value.startsWith(mark) && value.indexOf(mark, 3) < 0) return mark;
		}
		return null;
	}

	/** Une valeur sans ses guillemets ni son commentaire. */
	private static String value(String raw) {
		String text = raw.strip();
		for (String mark : List.of("\"\"\"", "'''", "\"", "'")) {
			if (!text.startsWith(mark)) continue;
			int end = text.indexOf(mark, mark.length());
			// Dans un texte entre guillemets, le guillemet lui-même s'écrit \" ou ''.
			while (end > 0 && mark.length() == 1 && (mark.equals("\"") ? text.charAt(end - 1) == '\\' : text.startsWith("''", end))) {
				end = text.indexOf(mark, end + (mark.equals("\"") ? 1 : 2));
			}
			if (end < 0) return "";
			return text.substring(mark.length(), end).replace(mark.equals("'") ? "''" : "\\\"", mark.equals("'") ? "'" : "\"");
		}
		if (text.startsWith("[")) return list(text);
		if (text.startsWith("#") || text.startsWith("|") || text.startsWith(">")) return "";
		int comment = text.indexOf(" #");
		return comment < 0 ? text : text.substring(0, comment).strip();
	}

	private static String list(String text) {
		int end = text.indexOf(']');
		List<String> all = new ArrayList<>();
		for (String part : text.substring(1, end < 0 ? text.length() : end).split(",")) {
			String one = value(part.replace("[", ""));
			if (!one.isEmpty()) all.add(one);
		}
		return String.join(", ", all);
	}
}
