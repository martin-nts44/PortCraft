package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import portcraft.server.Property.Category;
import portcraft.server.Property.Format;
import portcraft.server.Property.Type;
import portcraft.server.Property.Words;

class PropertyTest {
	private static final List<String> VERSIONS = List.of("1.21", "1.21.1", "1.21.2", "1.21.3", "1.21.4", "1.21.5", "1.21.6", "1.21.7", "1.21.8",
			"1.21.9", "1.21.10", "1.21.11", "26.1", "26.1.1", "26.1.2", "26.2", "26.3", "26.4", "26.4.1");
	/** Les largeurs prévues dans les écrans : le nom d'un réglage, le bouton de sa valeur, une infobulle et la page d'un texte. */
	private static final int LABEL = 164;
	private static final int VALUE = 108;
	private static final int TOOLTIP = 170;
	private static final int PAGE = 300;

	/** Largeur d'un texte avec la police du jeu. */
	private static int width(String text) {
		int width = 0;
		for (char c : text.toCharArray()) {
			width += "i.,:;!'|".indexOf(c) >= 0 ? 2 : "l".indexOf(c) >= 0 ? 3 : "tI \"()îï*[]{}".indexOf(c) >= 0 ? 4 : "fk<>".indexOf(c) >= 0 ? 5
					: "«»@".indexOf(c) >= 0 ? 7 : c == '…' ? 8 : c == 'œ' ? 10 : 6;
		}
		return width;
	}

	private static int lines(String text, int most) {
		int lines = 1;
		int used = 0;
		for (String word : text.split(" ")) {
			int size = width(word);
			assertTrue(size <= most, "mot trop long : " + word);
			if (used > 0 && used + 4 + size > most) {
				lines++;
				used = 0;
			}
			used += (used > 0 ? 4 : 0) + size;
		}
		return lines;
	}

	private static Property get(String key, String version) {
		return Property.of(version, Map.of()).stream().filter(property -> property.key().equals(key)).findFirst().orElseThrow();
	}

	private static List<Property> everywhere() {
		List<Property> all = new ArrayList<>(Property.all());
		for (String version : VERSIONS) {
			all.addAll(Property.of(version, Map.of()));
			all.addAll(Property.of(version, true, Map.of()));
		}
		return all;
	}

	@Test
	void everyEntryIsSound() {
		Set<String> keys = new HashSet<>();
		Category last = Category.GENERAL;
		for (Property property : Property.all()) {
			assertTrue(keys.add(property.key()), "deux fois : " + property.key());
			assertTrue(property.key().matches("[a-z0-9.-]+"), property.key());
			assertTrue(property.category().compareTo(last) >= 0, "rangés par catégorie");
			last = property.category();
			if (property.since() != null) assertTrue(VERSIONS.contains(property.since()), property.key());
			if (property.until() != null) assertTrue(VERSIONS.contains(property.until()), property.key());
		}
		assertEquals(81, keys.size());
		assertTrue(keys.containsAll(Property.USEFUL));
	}

	@Test
	void valuesAreSound() {
		for (Property property : everywhere()) {
			String key = property.key();
			if (property.def() != null) assertTrue(property.accepts(property.def()), key + " : valeur d'origine refusée");
			else assertTrue(property.traits().old() || property.traits().secret(), key);
			if (property.original() != null) assertTrue(property.accepts(property.original()), key);
			if (property.type() == Type.NUMBER) {
				assertTrue(property.min() < property.max(), key);
				for (long number : new long[] {property.min(), property.max()}) {
					assertTrue(property.accepts(Long.toString(number)), key);
					assertTrue(property.accepts(Long.toString(property.step(number, true))), key);
					assertTrue(property.accepts(Long.toString(property.step(number, false))), key);
				}
				if (property.min() > Long.MIN_VALUE) assertFalse(property.accepts(Long.toString(property.min() - 1)), key);
				if (property.max() < Long.MAX_VALUE) assertFalse(property.accepts(Long.toString(property.max() + 1)), key);
			}
			assertEquals(property.type() == Type.CHOICE, !property.values().isEmpty(), key);
			assertEquals(property.values().size(), property.traits().names().size(), key);
			if (property.type() != Type.TEXT) assertEquals(Format.ANY, property.traits().format(), key);
			if (property.type() == Type.YES_NO && property.traits().safe() != null) assertNotNull(property.warning(), key);
			assertFalse(property.traits().secret() && property.type() != Type.TEXT, key);
		}
	}

	@Test
	void textsFitOnScreen() {
		for (Property property : everywhere()) {
			String key = property.key();
			for (boolean french : new boolean[] {false, true}) {
				String label = pick(property.label(), french);
				// Les bornes d'un nombre sont écrites sur la seconde ligne.
				assertTrue(lines(label, LABEL) <= (property.type() == Type.NUMBER ? 1 : 2), key + " : nom trop long, " + width(label));
				String help = pick(property.help(), french);
				String warning = property.warning() == null ? "" : pick(property.warning(), french);
				assertTrue(lines(help, TOOLTIP) + lines(warning, TOOLTIP) <= 16, key + " : infobulle trop haute");
				assertTrue(lines(help, PAGE) + lines(warning, PAGE) <= 9, key + " : page trop haute");
				for (Words name : property.traits().names()) assertTrue(width(pick(name, french)) <= VALUE, key + " : " + name);
			}
			assertTrue(property.help().french().endsWith(".") && property.help().english().endsWith("."), key);
			assertFalse(property.label().french().endsWith("."), key);
		}
	}

	private static String pick(Words words, boolean french) {
		String text = french ? words.french() : words.english();
		assertFalse(text.isBlank());
		assertEquals(text.strip(), text);
		return text;
	}

	@Test
	void comparesVersions() {
		Property code = get("enable-code-of-conduct", "1.21.9");
		assertEquals("1.21.9", code.since());
		for (String version : List.of("1.20.6", "1.21", "1.21.8", "1.21.2-rc1")) assertFalse(code.existsIn(version), version);
		for (String version : List.of("1.21.9", "1.21.10", "1.21.9-pre2", "26.1", "26.4.1")) assertTrue(code.existsIn(version), version);
		Property animals = get("spawn-animals", "1.21.1");
		assertTrue(animals.existsIn("1.21"));
		assertTrue(animals.existsIn("1.21.1"));
		assertFalse(animals.existsIn("1.21.2"));
		assertFalse(animals.existsIn("26.1"));
		for (String unknown : new String[] {null, "", "25w14a", "?"}) assertTrue(animals.existsIn(unknown));
	}

	/** Le nombre de clés que le jeu écrit lui-même dans chaque version, relevé dans son code. */
	@Test
	void showsWhatEachVersionKnows() {
		Map<String, Integer> written = Map.of("1.21.1", 61, "1.21.2", 61, "1.21.8", 61, "1.21.9", 66, "1.21.11", 67, "26.2", 69, "26.3", 69, "26.4.1", 73);
		written.forEach((version, count) -> assertEquals(count.intValue(),
				Property.of(version, Map.of()).stream().filter(property -> property.traits().rule() == null).count(), version));
	}

	@Test
	void followsTheVersion() {
		assertEquals("false", get("white-list", "26.2").def());
		assertEquals("true", get("white-list", "26.3").def());
		assertEquals("false", get("white-list", "26.3").original());
		assertFalse(get("hardcore", "1.21.1").traits().creation());
		assertTrue(get("hardcore", "1.21.2").traits().creation());
		assertNull(get("hardcore", "1.21.2").warning());
		assertFalse(get("level-type", "26.1").values().contains("minecraft:flat_all_dimensions"));
		assertEquals("Plat partout", get("level-type", "26.2").nameOf("flat_all_dimensions").french());
		assertNull(get("spawn-monsters", "1.21.8").traits().rule());
		assertEquals("spawnMonsters", get("spawn-monsters", "1.21.10").traits().rule());
		assertEquals("spawn_monsters", get("spawn-monsters", "26.4").traits().rule());
	}

	@Test
	void showsTheFileToo() {
		Map<String, String> file = new LinkedHashMap<>();
		file.put("spawn-animals", "true");
		file.put("resource-pack-hash", "");
		file.put("mod-option", "TRUE");
		file.put("mod-token", "abc");
		List<Property> shown = Property.of("26.4.1", file);
		assertEquals(73 + 4 + 4, shown.size());
		Property option = shown.get(shown.size() - 2);
		assertEquals("mod-option", option.key());
		assertEquals(Category.OTHER, option.category());
		assertEquals(Type.YES_NO, option.type());
		assertTrue(shown.get(shown.size() - 1).traits().secret());
		// Avant 1.21, on ne montre que ce que le serveur a lui-même écrit.
		assertEquals(4, Property.of("1.20.4", file).size());
		assertFalse(Property.of("1.20.4", Map.of()).isEmpty());
	}

	@Test
	void acceptsWhatTheServerAccepts() {
		check("pvp", List.of("true", "FALSE"), List.of("", "oui", "1", "true "));
		check("view-distance", List.of("2", "32"), List.of("", "1", "33", "10 ", "dix", "1.5", "99999999999999999999"));
		check("difficulty", List.of("hard", "0", "3"), List.of("", "4", "difficile", "-1"));
		check("level-type", List.of("minecraft:flat", "FLAT", "mod:lune"), List.of("un monde", ""));
		check("region-file-compression", List.of("lz4"), List.of("0", "zip"));
		check("level-name", List.of("world", "Ma survie (2)"), List.of("", ".", "..", "a/b", "a\\b", "C:", "fin. "));
		check("server-ip", List.of("", "127.0.0.1", "::1", "mon-pc.local"), List.of("127.0.0.1:25565", "http://a", "a b"));
		check("resource-pack", List.of("", "https://exemple.org/pack.zip?a=1"), List.of("exemple.org", "file:///C:/pack.zip", "https://", "https://a b"));
		check("resource-pack-sha1", List.of("", "0123456789abcdefABCDEF012345678901234567"), List.of("abc", "z123456789abcdefABCDEF012345678901234567"));
		check("resource-pack-id", List.of("", "123e4567-e89b-12d3-a456-426614174000"), List.of("123"));
		check("generator-settings", List.of("", "{}", "{\"layers\":[{\"block\":\"stone\",\"height\":1}]}"), List.of("[]", "{layers:1}", "{} {}", "{", "null"));
		check("resource-pack-prompt", List.of("", "\"Prends-le !\"", "{\"text\":\"a\"}"), List.of("Prends-le !", "12", "null", "true"));
		Property key = get("management-server-secret", "1.21.9");
		assertTrue(key.accepts("0123456789abcdefghijABCDEFGHIJ0123456789"));
		assertFalse(key.accepts(""));
	}

	private static void check(String key, List<String> good, List<String> bad) {
		Property property = get(key, "1.21.1");
		for (String value : good) assertTrue(property.accepts(value), key + " devrait accepter « " + value + " »");
		for (String value : bad) assertFalse(property.accepts(value), key + " devrait refuser « " + value + " »");
	}

	@Test
	void readsValuesLikeTheGame() {
		assertEquals("hard", get("difficulty", null).plain("3"));
		assertEquals("Créatif", get("gamemode", null).nameOf("1").french());
		assertNull(get("gamemode", null).nameOf("autre"));
		assertEquals("minecraft:flat", get("level-type", null).plain("Flat"));
		assertEquals("true", get("online-mode", null).plain("TRUE"));
		assertFalse(get("online-mode", null).risky("TRUE"));
		assertTrue(get("online-mode", null).risky("false"));
		assertFalse(get("pvp", null).risky("false"));
		assertEquals("127.0.0.1", get("server-ip", null).original());
	}

	@Test
	void stepsGrowWithTheNumber() {
		Property players = get("max-players", null);
		assertEquals(21, players.step(20, true));
		assertEquals(1, players.step(1, false));
		assertEquals(61_000, get("max-tick-time", null).step(60_000, true));
		assertEquals(90, get("entity-broadcast-range-percentage", null).step(100, false));
		assertEquals(25_566, get("server-port", null).step(25_565, true));
	}

	@Test
	void typedTextIsTranslated() {
		Property motd = get("motd", null);
		assertEquals("§aSalut & à tous\nici", motd.fromTyped(" &aSalut & à tous\\nici "));
		assertEquals("&aSalut & à tous\\nici", motd.toTyped("§aSalut & à tous\nici"));
		Property prompt = get("resource-pack-prompt", null);
		assertEquals("\"Dis \\\"oui\\\" !\"", prompt.fromTyped("Dis \"oui\" !"));
		assertEquals("Dis \"oui\" !", prompt.toTyped("\"Dis \\\"oui\\\" !\""));
		assertEquals("{\"text\":\"a\"}", prompt.fromTyped("{\"text\":\"a\"}"));
		assertEquals("", prompt.fromTyped(" "));
		assertEquals("\"null\"", prompt.fromTyped("null"));
		assertEquals("null", prompt.toTyped("null"), "déjà dans le fichier");
		for (String typed : List.of("oui", "12", "null", "true", "\"a\"", "{", "[]")) assertTrue(prompt.accepts(prompt.fromTyped(typed)), typed);
	}

	@Test
	void findsByNameOrKey() {
		assertTrue(get("difficulty", null).named("DIFFICULTE"));
		assertTrue(get("view-distance", null).named("vue distance"));
		assertTrue(get("view-distance", null).named("view-dist"));
		assertFalse(get("view-distance", null).named("vue mode"));
		assertTrue(get("hardcore", null).explains("mort"));
	}

	private static List<String> found(String query) {
		return Property.search(Property.of("1.21.1", Map.of()), query).stream().map(Property::key).toList();
	}

	@Test
	void searchesExplanationsAndWarningsToo() {
		assertTrue(found("mémoire").containsAll(List.of("max-players", "view-distance")));
		assertTrue(found("triche").containsAll(List.of("allow-flight", "op-permission-level")));
		assertTrue(found("chunk").containsAll(List.of("view-distance", "simulation-distance", "sync-chunk-writes")));
		assertTrue(found("créatif").contains("gamemode"));
		assertEquals("view-distance", found("distance de vue").get(0), "le nom passe avant l'explication");
		assertEquals(found("distance").size(), new HashSet<>(found("distance")).size());
		assertEquals(List.of(), found("zzz"));
	}

	/** Paper écrit -1 de lui-même : ce n'est ni une erreur, ni une valeur à corriger. */
	@Test
	void pluginServersHaveTheirOwnHabits() {
		Map<String, Property> paper = new LinkedHashMap<>();
		Property.of("1.21.4", true, Map.of("pause-when-empty-seconds", "-1")).forEach(property -> paper.put(property.key(), property));
		Property pause = paper.get("pause-when-empty-seconds");
		assertTrue(pause.accepts("-1") && pause.accepts("0") && !pause.accepts("-2"));
		assertEquals("-1", pause.original());
		assertFalse(pause.risky("-1"));
		assertEquals("60", get("pause-when-empty-seconds", "1.21.4").original());
		assertTrue(get("pause-when-empty-seconds", "1.21.4").accepts("-1"));
		assertTrue(paper.get("sync-chunk-writes").warning().french().contains("Paper"));
		assertFalse(get("sync-chunk-writes", "1.21.4").warning().french().contains("Paper"));
		assertEquals(Property.of("1.21.4", Map.of()).size(), paper.size());
	}

	@Test
	void appliesOnlyWhatACommandCanChange() {
		assertEquals("difficulty hard", get("difficulty", null).command("3"));
		assertEquals("defaultgamemode creative", get("gamemode", null).command("creative"));
		assertEquals("whitelist off", get("white-list", null).command("false"));
		assertEquals("setidletimeout 5", get("player-idle-timeout", null).command("5"));
		assertNull(get("max-players", null).command("5"));
	}

	@Test
	void readsARuleInTheConsole() {
		List<String> console = new ArrayList<>(List.of("[12:00:00] [Server thread/INFO]: Gamerule pvp is currently set to: true"));
		assertEquals(Boolean.TRUE, Property.ruleIn(console, "pvp"));
		assertNull(Property.ruleIn(console, "spawn_monsters"));
		console.add("[12:00:01 INFO]: <Alex> Gamerule pvp is now set to: false");
		assertEquals(Boolean.TRUE, Property.ruleIn(console, "pvp"), "un joueur ne peut pas l'imiter");
		console.add("[12:00:02 INFO]: [Alex: Gamerule pvp is now set to: false]");
		assertEquals(Boolean.FALSE, Property.ruleIn(console, "pvp"));
		console.add("[24déc.2026 12:00:03.123] [Server thread/INFO] [net.minecraft.server.MinecraftServer/]: Game rule minecraft:pvp is already set to true");
		assertEquals(Boolean.TRUE, Property.ruleIn(console, "pvp"));
	}
}
