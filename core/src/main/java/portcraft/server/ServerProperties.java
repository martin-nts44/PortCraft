package portcraft.server;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Properties;

/** Le fichier server.properties d'un serveur. Garde l'ordre, les commentaires et les clés inconnues. */
public final class ServerProperties {
	private static final String FILE = "server.properties";
	private static final String ORIGINAL = "server.properties.avant-portcraft";

	private final Path file;
	private final List<Line> lines = new ArrayList<>();
	private boolean changed;

	/** Une ligne du fichier, avec ses suites ; {@code key} est nulle pour un commentaire ou une ligne vide. */
	private record Line(String key, String value, String text) {
	}

	private ServerProperties(Path file) {
		this.file = file;
	}

	/** Un fichier absent donne un contenu vide : le serveur complétera avec ses valeurs par défaut. */
	public static ServerProperties load(Path directory) throws IOException {
		ServerProperties properties = new ServerProperties(directory.resolve(FILE));
		if (Files.exists(properties.file)) properties.parse(decode(Files.readAllBytes(properties.file)));
		return properties;
	}

	/** Comme Minecraft : UTF-8, et à défaut l'ancien encodage de Java. */
	private static String decode(byte[] content) {
		try {
			String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
			// La marque que posait l'ancien Bloc-notes : elle se collerait au nom du premier réglage.
			return text.startsWith("\uFEFF") ? text.substring(1) : text;
		} catch (CharacterCodingException e) {
			return new String(content, StandardCharsets.ISO_8859_1);
		}
	}

	private void parse(String content) throws IOException {
		String[] physical = content.split("\r\n|\r|\n", -1);
		int count = physical.length > 0 && physical[physical.length - 1].isEmpty() ? physical.length - 1 : physical.length;
		for (int i = 0; i < count; i++) {
			String start = physical[i].stripLeading();
			if (start.isEmpty() || start.startsWith("#") || start.startsWith("!")) {
				lines.add(new Line(null, null, physical[i]));
				continue;
			}
			StringBuilder text = new StringBuilder(physical[i]);
			while (continues(physical[i]) && i + 1 < count) text.append('\n').append(physical[++i]);
			Properties one = new Properties();
			try {
				// La lecture de Java connaît toutes les façons d'écrire une clé et de protéger un caractère.
				one.load(new StringReader(text.toString()));
			} catch (IllegalArgumentException e) {
				throw new IOException(file.getFileName() + " : ligne illisible", e);
			}
			one.forEach((key, value) -> lines.add(new Line((String) key, (String) value, text.toString())));
		}
	}

	/** Une ligne finie par un nombre impair de barres se poursuit sur la suivante. */
	private static boolean continues(String line) {
		int bars = 0;
		while (bars < line.length() && line.charAt(line.length() - 1 - bars) == '\\') bars++;
		return bars % 2 == 1;
	}

	/** {@code null} si la clé n'est pas dans le fichier. */
	public String get(String key) {
		// Une clé écrite deux fois : c'est la dernière qui compte.
		for (int i = lines.size() - 1; i >= 0; i--) if (key.equals(lines.get(i).key)) return lines.get(i).value;
		return null;
	}

	/** Toutes les clés du fichier, dans l'ordre. */
	public List<String> keys() {
		return lines.stream().map(Line::key).filter(Objects::nonNull).distinct().toList();
	}

	public void set(String key, String value) {
		if (value.equals(get(key))) return;
		Line line = new Line(key, value, escape(key, true) + "=" + escape(value, false));
		int place = -1;
		for (int i = lines.size() - 1; i >= 0; i--) {
			if (!key.equals(lines.get(i).key)) continue;
			if (place >= 0) lines.remove(place);
			place = i;
		}
		if (place < 0) lines.add(line);
		else lines.set(place, line);
		changed = true;
	}

	/** Retire la clé : le serveur reprendra sa valeur par défaut. */
	public void remove(String key) {
		if (lines.removeIf(line -> key.equals(line.key))) changed = true;
	}

	/** Vrai s'il reste des changements à enregistrer. */
	public boolean changed() {
		return changed;
	}

	/** Enregistre. La toute première fois, l'original est copié à côté, sous le nom « server.properties.avant-portcraft ». */
	public void save() throws IOException {
		Path original = file.resolveSibling(ORIGINAL);
		if (Files.exists(file) && !Files.exists(original)) Files.copy(file, original);
		StringBuilder text = new StringBuilder();
		for (Line line : lines) text.append(line.text).append('\n');
		ServerBook.replace(file, text.toString().getBytes(StandardCharsets.UTF_8));
		changed = false;
	}

	/** Tout ce qui sort de l'ASCII est écrit en \\uXXXX : le fichier se lit alors pareil dans les deux encodages. */
	private static String escape(String text, boolean key) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			switch (c) {
				case '\\' -> out.append("\\\\");
				case '\n' -> out.append("\\n");
				case '\r' -> out.append("\\r");
				case '\t' -> out.append("\\t");
				case ' ' -> out.append(key || i == 0 ? "\\ " : " ");
				case '=', ':', '#', '!' -> out.append(key ? "\\" : "").append(c);
				default -> {
					if (c >= 0x20 && c < 0x7f) out.append(c);
					else out.append(String.format("\\u%04X", (int) c));
				}
			}
		}
		return out.toString();
	}
}
