package portcraft.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

/**
 * Un réglage connu de server.properties.
 *
 * @param min pour {@link Type#NUMBER}
 * @param values pour {@link Type#CHOICE}
 * @param def valeur que prend le serveur si la clé est absente ; {@code null} si elle dépend du serveur
 * @param since première version de Minecraft qui le connaît ({@code null} : toutes)
 * @param until dernière version qui le connaît ({@code null} : toutes)
 * @param warning {@code null} s'il n'y a rien à craindre
 */
public record Property(String key, Type type, long min, long max, List<String> values, String def, String since, String until,
		Category category, Words label, Words help, Words warning, Traits traits) {
	public enum Type { YES_NO, NUMBER, CHOICE, TEXT }

	/** {@link #OTHER} : ce que le fichier contient et que Portcraft ne connaît pas. */
	public enum Category { GENERAL, PLAYERS, WORLD, RULES, PERFORMANCE, NETWORK, SECURITY, RESOURCE_PACK, REMOTE, OTHER }

	/** Un texte dans les deux langues du mod. */
	public record Words(String english, String french) {
	}

	/**
	 * Ce qui ne concerne que certains réglages.
	 *
	 * @param format ce qu'un {@link Type#TEXT} doit contenir
	 * @param names le nom de chaque valeur d'un {@link Type#CHOICE}, dans le même ordre
	 * @param safe la valeur à garder avec Portcraft, ou {@code null} si toutes se valent
	 * @param rule la règle du jeu qui remplace ce réglage dans cette version, ou {@code null}
	 * @param secret à ne montrer ni à l'écran ni dans le journal
	 * @param creation ne sert qu'à la création du monde
	 * @param old ancien nom : à montrer s'il est dans le fichier, jamais à proposer
	 */
	public record Traits(Format format, List<Words> names, String safe, String rule, boolean secret, boolean creation, boolean old) {
	}

	/** Ce qu'un texte doit contenir pour que le serveur l'accepte. */
	public enum Format {
		ANY,
		/** Une ou deux lignes, avec des couleurs. */
		MOTD,
		/** Un message du jeu, en JSON dans le fichier ; le joueur, lui, tape du texte simple. */
		MESSAGE,
		LINK, ADDRESS, FOLDER, SHA1, UUID, JSON, KEY
	}

	/** Ce qui sert le plus entre amis, dans l'ordre où le montrer. */
	public static final List<String> USEFUL = List.of("difficulty", "gamemode", "pvp", "max-players", "view-distance", "enable-command-block",
			"spawn-protection", "motd");

	/** Portcraft ne connaît les réglages qu'à partir de cette version. */
	private static final String OLDEST = "1.21";
	private static final int LAST_PORT = 0xFFFF;

	private static final Pattern VERSION = Pattern.compile("(\\d{1,6}(?:\\.\\d{1,6}){1,3})(?:[-+ ].*)?");
	private static final Pattern NUMBER = Pattern.compile("-?\\d{1,19}");
	private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
	private static final Pattern ADDRESS = Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9._-]*[A-Za-z0-9])?|(?=.*:.*:)[0-9A-Fa-f:.]+(?:%\\w+)?");
	private static final Pattern FOLDER = Pattern.compile("[^\\\\/:*?\"<>|\\p{Cntrl}]*[^\\\\/:*?\"<>|\\p{Cntrl}. ]");
	private static final Pattern SHA1 = Pattern.compile("[0-9A-Fa-f]{40}");
	private static final Pattern UUID = Pattern.compile("[0-9A-Fa-f]{8}(?:-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}");
	private static final Pattern KEY = Pattern.compile("[A-Za-z0-9]{40}");
	private static final Pattern HIDDEN = Pattern.compile("password|secret|token");

	private static final Words UNKNOWN = new Words("Portcraft doesn't know this setting. It comes from the server, a mod or another version of Minecraft.",
			"Portcraft ne connaît pas ce réglage. Il vient du serveur, d'un mod ou d'une autre version de Minecraft.");

	// ---- Les valeurs ----

	/** Vrai si le serveur acceptera cette valeur telle quelle. */
	public boolean accepts(String value) {
		return switch (type) {
			case YES_NO -> value.equalsIgnoreCase("true") || value.equalsIgnoreCase("false");
			case NUMBER -> inRange(value);
			// Un pack de données peut ajouter des types de monde : ils ont un identifiant, comme ceux du jeu.
			case CHOICE -> values.contains(plain(value)) || def.contains(":") && IDENTIFIER.matcher(plain(value)).matches();
			case TEXT -> fits(value);
		};
	}

	private boolean inRange(String value) {
		if (!NUMBER.matcher(value).matches()) return false;
		try {
			long number = Long.parseLong(value);
			return number >= min && number <= max;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	private boolean fits(String value) {
		return switch (traits.format) {
			case ANY, MOTD -> true;
			case FOLDER -> FOLDER.matcher(value).matches();
			case KEY -> KEY.matcher(value).matches();
			case MESSAGE -> value.isEmpty() || message(value) != null;
			case LINK -> value.isEmpty() || isLink(value);
			case ADDRESS -> value.isEmpty() || ADDRESS.matcher(value).matches();
			case SHA1 -> value.isEmpty() || SHA1.matcher(value).matches();
			case UUID -> value.isEmpty() || UUID.matcher(value).matches();
			case JSON -> value.isEmpty() || json(value) instanceof JsonObject;
		};
	}

	private static boolean isLink(String value) {
		try {
			URI link = new URI(value);
			return ("https".equalsIgnoreCase(link.getScheme()) || "http".equalsIgnoreCase(link.getScheme())) && link.getHost() != null;
		} catch (URISyntaxException e) {
			return false;
		}
	}

	/** {@code null} si ce n'est pas du JSON bien écrit. Le jeu ne tolère rien : nous non plus. */
	private static JsonElement json(String text) {
		try (JsonReader reader = new JsonReader(new StringReader(text))) {
			JsonElement element = new Gson().getAdapter(JsonElement.class).read(reader);
			return reader.peek() == JsonToken.END_DOCUMENT ? element : null;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	private static JsonElement message(String text) {
		JsonElement element = json(text);
		boolean good = element != null && (element.isJsonObject() || element.isJsonArray()) || element instanceof JsonPrimitive primitive && primitive.isString();
		return good ? element : null;
	}

	/** La même valeur écrite d'une seule façon : le jeu accepte aussi « TRUE », le numéro d'une difficulté, et « flat » sans « minecraft: ». */
	public String plain(String value) {
		if (type == Type.YES_NO) return value.equalsIgnoreCase("true") ? "true" : value.equalsIgnoreCase("false") ? "false" : value;
		if (type != Type.CHOICE || values.contains(value)) return value;
		if (def.contains(":")) {
			String lower = value.toLowerCase(Locale.ROOT);
			return lower.contains(":") ? lower : "minecraft:" + lower;
		}
		boolean numbered = value.length() == 1 && value.charAt(0) >= '0' && value.charAt(0) < '0' + values.size();
		return numbered && (key.equals("difficulty") || key.equals("gamemode")) ? values.get(value.charAt(0) - '0') : value;
	}

	/** Le nom d'une valeur de {@link Type#CHOICE}, ou {@code null} si Portcraft ne la connaît pas. */
	public Words nameOf(String value) {
		int place = values.indexOf(plain(value));
		return place < 0 ? null : traits.names.get(place);
	}

	/** La valeur où ramener ce réglage : celle qui convient à Portcraft, sinon celle du jeu. {@code null} : retirer la clé. */
	public String original() {
		return traits.safe != null ? traits.safe : def;
	}

	/** Vrai si cette valeur peut gêner les amis ou affaiblir le serveur. */
	public boolean risky(String value) {
		return traits.safe != null && !traits.safe.equals(plain(value));
	}

	/** Un nombre un peu plus grand ou plus petit, d'autant plus loin que le nombre est grand, sans sortir des bornes. */
	public long step(long from, boolean up) {
		long by = 1;
		// Pour un port, on veut le suivant, pas mille plus loin.
		if (max != LAST_PORT) for (long size = Math.abs(from) / 100; size > 0; size /= 10) by *= 10;
		long to = up ? from > Long.MAX_VALUE - by ? Long.MAX_VALUE : from + by : from - by;
		return Math.max(min, Math.min(max, to));
	}

	// ---- Ce que le joueur tape ----

	/** La valeur du fichier, telle que le joueur la lit et la modifie. */
	public String toTyped(String value) {
		return switch (traits.format) {
			case MOTD -> value.replace("\n", "\\n").replaceAll("§([0-9a-fk-or])", "&$1");
			case MESSAGE -> message(value) instanceof JsonPrimitive text ? text.getAsString() : value;
			default -> value;
		};
	}

	/** Ce que le joueur a tapé, tel qu'il faut l'écrire dans le fichier. */
	public String fromTyped(String typed) {
		// Une espace oubliée à la fin suffit pour que le serveur refuse un nombre ou une adresse.
		String text = typed.strip();
		return switch (traits.format) {
			case MOTD -> text.replace("\\n", "\n").replaceAll("&([0-9a-fk-or])", "§$1");
			case MESSAGE -> text.isEmpty() || message(text) != null ? text : new JsonPrimitive(text).toString();
			default -> text;
		};
	}

	/** Vrai si chaque mot cherché est dans le nom ou la clé, sans tenir compte des accents ni des majuscules. */
	public boolean named(String query) {
		return contains(label.english + " " + label.french + " " + key, query);
	}

	/** Comme {@link #named}, mais dans tout ce que Portcraft dit de ce réglage. */
	public boolean explains(String query) {
		StringBuilder all = new StringBuilder(key);
		Stream.concat(Stream.of(label, help, warning), traits.names.stream()).filter(Objects::nonNull)
				.forEach(words -> all.append(' ').append(words.english).append(' ').append(words.french));
		return contains(all.toString(), query);
	}

	/** Les réglages qui portent ce nom, puis ceux dont l'explication en parle. */
	public static List<Property> search(List<Property> known, String query) {
		return Stream.concat(known.stream().filter(property -> property.named(query)),
				known.stream().filter(property -> !property.named(query) && property.explains(query))).toList();
	}

	private static boolean contains(String text, String query) {
		String all = simple(text);
		return Arrays.stream(simple(query).strip().split("\\s+")).allMatch(all::contains);
	}

	private static String simple(String text) {
		return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
	}

	// ---- Le serveur en marche ----

	/** La commande qui applique cette valeur tout de suite, ou {@code null} s'il faut attendre le prochain démarrage. */
	public String command(String value) {
		return switch (key) {
			case "difficulty" -> "difficulty " + plain(value);
			case "gamemode" -> "defaultgamemode " + plain(value);
			case "white-list" -> plain(value).equals("true") ? "whitelist on" : "whitelist off";
			case "player-idle-timeout" -> "setidletimeout " + value;
			default -> null;
		};
	}

	/** La dernière valeur d'une règle du jeu annoncée dans la console, ou {@code null} si rien ne la donne. */
	public static Boolean ruleIn(List<String> console, String rule) {
		// Le début de la ligne est écrit par le serveur : un joueur ne peut pas l'imiter dans la discussion.
		Pattern said = Pattern.compile("\\[[^\\[\\]]*](?: ?(?:\\[[^\\[\\]]*]|\\([^()]*\\)))*:? "
				+ "(?:\\[[^\\[\\]:]+: )?Game ?rule (?:minecraft:)?" + Pattern.quote(rule)
				+ " is (?:currently|now|already) set to:? (true|false)]?");
		for (int i = console.size() - 1; i >= 0; i--) {
			Matcher line = said.matcher(console.get(i));
			if (line.matches()) return Boolean.valueOf(line.group(1));
		}
		return null;
	}

	// ---- Les versions ----

	/** Vrai si cette version de Minecraft connaît ce réglage. Vrai aussi si la version est inconnue. */
	public boolean existsIn(String gameVersion) {
		int[] version = numbers(gameVersion);
		if (version == null) return true;
		return (since == null || Arrays.compare(version, numbers(since)) >= 0) && (until == null || Arrays.compare(version, numbers(until)) <= 0);
	}

	/** « 1.21.9 » vient avant « 1.21.10 », puis « 26.1 ». Une préversion compte comme la version qu'elle prépare ; {@code null} : illisible. */
	private static int[] numbers(String version) {
		Matcher found = VERSION.matcher(version == null ? "" : version);
		return found.matches() ? Arrays.stream(found.group(1).split("\\.")).mapToInt(Integer::parseInt).toArray() : null;
	}

	// ---- Le catalogue ----

	/** Tous les réglages connus, rangés par catégorie. */
	public static List<Property> all() {
		return catalog(null, false);
	}

	/** Comme {@link #of(String, boolean, Map)}, pour un serveur sans plugins. */
	public static List<Property> of(String gameVersion, Map<String, String> file) {
		return of(gameVersion, false, file);
	}

	/**
	 * Les réglages à montrer pour un serveur, rangés par catégorie, tels que les comprend sa version.
	 *
	 * @param gameVersion {@code null} si elle est inconnue
	 * @param plugins vrai pour Paper et ses proches, qui n'ont pas toujours les mêmes habitudes que le serveur de Mojang
	 * @param file le contenu de son server.properties
	 */
	public static List<Property> of(String gameVersion, boolean plugins, Map<String, String> file) {
		int[] version = numbers(gameVersion);
		// Un serveur écrit tous ses réglages dès son premier démarrage : pour une version trop ancienne, son fichier en sait plus que nous.
		boolean trustFile = version != null && !file.isEmpty() && Arrays.compare(version, numbers(OLDEST)) < 0;
		Set<String> unknown = new LinkedHashSet<>(file.keySet());
		List<Property> shown = new ArrayList<>();
		for (Property property : catalog(gameVersion, plugins)) {
			boolean there = unknown.remove(property.key);
			boolean offered = !property.traits.old && !trustFile && property.existsIn(gameVersion);
			if (there || offered || property.traits.rule != null) shown.add(property);
		}
		for (String key : unknown) shown.add(unknown(key, file.get(key)));
		return shown;
	}

	private static Property unknown(String key, String value) {
		Type type = value.equalsIgnoreCase("true") || value.equalsIgnoreCase("false") ? Type.YES_NO : Type.TEXT;
		boolean secret = HIDDEN.matcher(key.toLowerCase(Locale.ROOT)).find();
		return new Property(key, type, 0, 0, List.of(), null, null, null, Category.OTHER, new Words(key, key), UNKNOWN, null,
				new Traits(Format.ANY, List.of(), null, null, secret, false, false));
	}

	private static final class Catalog {
		static final List<JsonObject> ENTRIES = read();

		private static List<JsonObject> read() {
			try (InputStream in = Property.class.getResourceAsStream("properties.json")) {
				if (in == null) throw new IOException("réglages absents du jar");
				List<JsonObject> all = new ArrayList<>();
				JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonArray().forEach(entry -> all.add(entry.getAsJsonObject()));
				return all;
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	private static List<Property> catalog(String gameVersion, boolean plugins) {
		int[] version = numbers(gameVersion);
		return Catalog.ENTRIES.stream().map(entry -> parse(at(entry, version, plugins))).sorted(Comparator.comparing(Property::category)).toList();
	}

	/** L'entrée telle qu'elle est sur ce serveur : « from » dit ce qui change et depuis quelle version, « plugins » ce qui change chez Paper. */
	private static JsonObject at(JsonObject entry, int[] version, boolean plugins) {
		JsonObject changed = new JsonObject();
		replace(changed, entry);
		if (version != null && entry.has("from")) {
			for (Map.Entry<String, JsonElement> change : entry.getAsJsonObject("from").entrySet()) {
				if (Arrays.compare(version, numbers(change.getKey())) >= 0) replace(changed, change.getValue().getAsJsonObject());
			}
		}
		if (plugins && entry.has("plugins")) replace(changed, entry.getAsJsonObject("plugins"));
		return changed;
	}

	private static void replace(JsonObject target, JsonObject fields) {
		fields.entrySet().forEach(field -> target.add(field.getKey(), field.getValue()));
	}

	private static Property parse(JsonObject json) {
		List<String> values = new ArrayList<>();
		List<Words> names = new ArrayList<>();
		if (json.has("values")) {
			json.getAsJsonArray("values").forEach(value -> values.add(value.getAsString()));
			json.getAsJsonArray("names").forEach(name -> names.add(words(name)));
		}
		Format format = json.has("format") ? Format.valueOf(json.get("format").getAsString()) : Format.ANY;
		Traits traits = new Traits(format, List.copyOf(names), text(json, "safe"), text(json, "rule"), json.has("secret"), json.has("creation"), json.has("old"));
		return new Property(json.get("key").getAsString(), Type.valueOf(json.get("type").getAsString()),
				json.has("min") ? json.get("min").getAsLong() : 0, json.has("max") ? json.get("max").getAsLong() : Integer.MAX_VALUE,
				List.copyOf(values), text(json, "def"), text(json, "since"), text(json, "until"), Category.valueOf(json.get("category").getAsString()),
				words(json.get("label")), words(json.get("help")), words(json.get("warning")), traits);
	}

	private static String text(JsonObject json, String field) {
		return json.has(field) ? json.get(field).getAsString() : null;
	}

	private static Words words(JsonElement json) {
		if (json == null || json.isJsonNull()) return null;
		return new Words(json.getAsJsonArray().get(0).getAsString(), json.getAsJsonArray().get(1).getAsString());
	}
}
