package portcraft.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import portcraft.core.PortcraftException;

class ModSheetTest {
	private static final String HASH = "ab".repeat(64);
	private static final String START = "{\"format\":1,\"game\":\"1.21.1\",\"protocol\":767";

	private static ModSheet read(String json) throws IOException {
		return ModSheet.read(json.getBytes(StandardCharsets.UTF_8));
	}

	/** Une fiche valide, plus ces champs. */
	private static ModSheet with(String fields) throws IOException {
		return read(START + "," + fields + "}");
	}

	private static void refused(String fields) {
		PortcraftException problem = assertThrows(PortcraftException.class, () -> with(fields), fields.length() > 200 ? fields.substring(0, 200) : fields);
		assertEquals(PortcraftException.Reason.OTHER_MOD_VERSION, problem.reason());
	}

	private static String many(int count, IntFunction<String> each) {
		return IntStream.range(0, count).mapToObj(each).collect(Collectors.joining(","));
	}

	private static ModSheet full() {
		SheetMod create = new SheetMod("create", "Create", "6.0.6", "create-1.21.1-6.0.6.jar", 16_000_000, HASH, List.of("flywheel"),
				new Origin(328085, 6641610, "create"), false);
		SheetMod carry = new SheetMod("carryon", "Carry On", "2.2.4", "", 0, "", List.of(), null, true);
		Map<String, Map<String, Names>> registries = Map.of("minecraft:block",
				Map.of("create", Names.of(Set.of("cogwheel", "deco/shaft")), "big", new Names(Set.of(), 500, "ab12")));
		GameContent content = new GameContent(registries, Set.of("lib:things"),
				List.of(new Channel("create:main", "play", "1", "", false), new Channel("jade:show", "configuration", "2", "clientbound", true)),
				List.of(new Extension("net.minecraft.world.item.Rarity", "", List.of("CREATE_BRASS", "ALPHA_ONE"))), Set.of("create:flag"),
				Set.of("create:map minecraft:item"), new Names(Set.of(), 26684, "cd34"), true);
		return new ModSheet(ModSheet.Kind.SERVER, "Alex", "1.21.1", 767, List.of(768, 779), "neoforge", "21.1.255", List.of(create, carry),
				Map.of("create", "create", "CREATE_BRASS", "create"), content);
	}

	@Test
	void comesBackTheSame() throws IOException {
		assertEquals(full(), ModSheet.read(full().write()));
	}

	@Test
	void saysNothingWhenEmpty() throws IOException {
		assertSame(ModSheet.UNKNOWN, ModSheet.read(new byte[0]));
		assertFalse(ModSheet.UNKNOWN.known());
		assertEquals(0, ModSheet.UNKNOWN.write().length);
	}

	@Test
	void acceptsTheOtherVersionsTheHostTranslates() {
		assertTrue(full().accepts(767));
		assertTrue(full().accepts(779));
		assertFalse(full().accepts(770));
	}

	@Test
	void readsTheSmallestSheetAndIgnoresUnknownFields() throws IOException {
		ModSheet sheet = with("\"later\":{\"a\":[1,{\"b\":null}],\"c\":\"x\"},\"mods\":[{\"id\":\"a\",\"color\":[true]}],\"other\":3");
		assertEquals(1, sheet.mods().size());
		assertEquals("a", sheet.mod("a").name());
		assertEquals("", sheet.loader());
		assertFalse(sheet.content().complete());
	}

	@Test
	void keepsOnlyAPlausibleHostName() throws IOException {
		assertEquals("Alex_64", with("\"host\":\"Alex_64\"").host());
		assertEquals("", read(START + "}").host());
		for (String bad : List.of("", "Alex Dupont", "§cAlex", "A".repeat(17), "a\\nb", "Éloïse")) assertEquals("", with("\"host\":\"" + bad + "\"").host(), bad);
	}

	@Test
	void cleansWhatWillBeShown() throws IOException {
		SheetMod mod = with("\"mods\":[{\"id\":\"a\",\"name\":\"§cFaux\\nnom\\u202e\",\"version\":\"" + "1".repeat(60) + "\"}]").mod("a");
		assertEquals("Faux nom", mod.name());
		assertEquals(40, mod.version().length());
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"\"mods\":[{}]",
			"\"mods\":[{\"id\":\"../a\"}]",
			"\"mods\":[{\"id\":\"\"}]",
			"\"mods\":[{\"id\":\"a\"},{\"id\":\"a\"}]",
			"\"mods\":[{\"id\":\"a\",\"file\":\"../a.jar\"}]",
			"\"mods\":[{\"id\":\"a\",\"file\":\"C:\\\\a.jar\"}]",
			"\"mods\":[{\"id\":\"a\",\"file\":\"a.exe\"}]",
			"\"mods\":[{\"id\":\"a\",\"size\":0}]",
			"\"mods\":[{\"id\":\"a\",\"size\":-5}]",
			"\"mods\":[{\"id\":\"a\",\"size\":209715201}]",
			"\"mods\":[{\"id\":\"a\",\"size\":1e99}]",
			"\"mods\":[{\"id\":\"a\",\"sha512\":\"abcd\"}]",
			"\"mods\":[{\"id\":\"a\",\"curseforge\":{\"project\":-1,\"file\":2}}]",
			"\"mods\":[{\"id\":\"a\",\"curseforge\":{\"project\":2147483648,\"file\":2}}]",
			"\"mods\":[{\"id\":\"a\",\"curseforge\":{\"project\":1}}]",
			"\"mods\":[{\"id\":\"a\",\"curseforge\":{\"project\":1,\"file\":2,\"slug\":\"a/../b\"}}]",
			"\"mods\":[{\"id\":\"a\",\"needs\":[\"b c\"]}]",
			"\"mods\":{}",
			"\"mods\":[\"a\"]",
			"\"owners\":{\"a b\":\"c\"}",
			"\"owners\":{\"a\":\"c/d\"}",
			"\"content\":{\"block\":{}}",
			"\"content\":{\"minecraft:block\":{\"Create\":[]}}",
			"\"content\":{\"minecraft:block\":{\"create\":[\"Gear\"]}}",
			"\"content\":{\"minecraft:block\":{\"create\":{\"count\":0,\"hash\":\"\"}}}",
			"\"content\":{\"minecraft:block\":{\"create\":{\"count\":1,\"hash\":\"xyz\"}}}",
			"\"optional\":[\"nothing\"]",
			"\"channels\":[{\"id\":\"a:b\"}]",
			"\"channels\":[{\"id\":\"a:b\",\"phase\":\"login\"}]",
			"\"channels\":[{\"id\":\"a:b\",\"phase\":\"play\",\"flow\":\"up\"}]",
			"\"enums\":[{\"values\":[]}]",
			"\"enums\":[{\"type\":\"a b\",\"values\":[]}]",
			"\"flags\":[\"a\"]",
			"\"dataMaps\":[\"a:b\"]",
			"\"blocks\":{\"count\":-1}",
			"\"protocol\":0",
			"\"protocol\":\"abc\"",
			"\"otherProtocols\":[-1]",
			"\"loader\":\"Néo\"",
			"\"game\":\"1.21.1 ; rm\"",
			"\"format\":2",
			"\"complete\":\"peut-être\"",
			"\"a\":1}{\"b\":2"})
	void refusesAnInvalidValue(String fields) {
		refused(fields);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{", " ", "[]", "null", "{\"format\":1}", "{\"format\":1,\"game\":\"1.21.1\"}", "{\"format\":1,\"protocol\":767}", "{\"game\":\"1.21.1\",\"protocol\":767}"})
	void refusesWhatIsNotASheet(String text) {
		assertThrows(PortcraftException.class, () -> read(text));
	}

	@Test
	void stopsAtTheFirstExcess() {
		refused("\"mods\":[" + many(1001, i -> "{\"id\":\"m" + i + "\"}") + "]");
		refused("\"mods\":[{\"id\":\"a\",\"needs\":[" + many(101, i -> "\"m" + i + "\"") + "]}]");
		refused("\"owners\":{" + many(4001, i -> "\"n" + i + "\":\"a\"") + "}");
		refused("\"content\":{\"minecraft:block\":{" + many(4001, i -> "\"n" + i + "\":[]") + "}}");
		refused("\"content\":{" + many(3, r -> "\"a:r" + r + "\":{" + many(1500, i -> "\"n" + i + "\":[]") + "}") + "}");
		refused("\"content\":{" + many(4001, i -> "\"a:r" + i + "\":{}") + "}");
		refused("\"content\":{\"minecraft:block\":{\"a\":[" + many(200_001, i -> "\"" + Integer.toString(i, 36) + "\"") + "]}}");
		refused("\"channels\":[" + many(10_001, i -> "{\"id\":\"a:" + i + "\",\"phase\":\"play\"}") + "]");
		refused("\"enums\":[" + many(201, i -> "{\"type\":\"a" + i + "\"}") + "]");
		refused("\"enums\":[" + many(2, i -> "{\"type\":\"a" + i + "\",\"values\":[" + many(5001, j -> "\"A\"") + "]}") + "]");
		refused("\"flags\":[" + many(2001, i -> "\"a:" + i + "\"") + "]");
		refused("\"dataMaps\":[" + many(2001, i -> "\"a:" + i + " a:b\"") + "]");
		refused("\"optional\":[" + many(2001, i -> "\"a:" + i + "\"") + "]");
		refused("\"otherProtocols\":[" + many(65, i -> "" + (i + 1)) + "]");
		refused("\"later\":" + "[".repeat(17) + "]".repeat(17));
		refused("\"later\":" + "[".repeat(500_000));
		refused("\"later\":\"" + "x".repeat(2 * 1024 * 1024) + "\"");
	}

	@Test
	void countsAcrossRepeatedFields() {
		refused(many(2, part -> "\"mods\":[" + many(600, i -> "{\"id\":\"m" + part + "-" + i + "\"}") + "]"));
	}

	/** L'hôte ne doit rien envoyer que son ami refuserait, même si un mod emploie des noms étranges. */
	@Test
	void neverWritesWhatWouldBeRefused() throws IOException {
		SheetMod odd = new SheetMod("odd", " §k ", "v".repeat(100), "a:b.jar", 300L * 1024 * 1024, "zz", List.of("a b", "ok"), new Origin(0, 5, "x"), false);
		SheetMod bad = new SheetMod("bad id", "Bad", "1", "", 0, "", List.of(), null, false);
		GameContent content = new GameContent(Map.of("minecraft:item", Map.of("odd", Names.of(Set.of("fine", "x".repeat(200))), "Bad", Names.of(Set.of("a"))), "nope",
				Map.of("a", Names.of(Set.of("b")))), Set.of("nope"), List.of(new Channel("odd:" + "x".repeat(200), "play", "1", "", false)),
				List.of(new Extension("a b", "", List.of("X")), new Extension("A", "", List.of("É", "X"))), Set.of("nope"), Set.of("nope"), null, true);
		ModSheet sheet = new ModSheet(ModSheet.Kind.WORLD, "Pas un pseudo", "1.21.1", 767, List.of(), "fabric", "0.19.3", List.of(odd, bad), Map.of("a b", "c", "d", "e f"), content);
		ModSheet read = ModSheet.read(sheet.write());
		assertEquals("", read.host());
		assertEquals(List.of("odd"), read.mods().stream().map(SheetMod::id).toList());
		assertEquals(new SheetMod("odd", "odd", "v".repeat(39) + "…", "", 0, "", List.of("ok"), null, false), read.mod("odd"));
		assertEquals(Map.of("minecraft:item", Map.of("odd", Names.of(Set.of("fine")))), read.content().registries());
		assertEquals(List.of(new Extension("A", "", List.of("X"))), read.content().enums());
		assertTrue(read.owners().isEmpty());
	}

	/** Le contenu du jeu lui-même est le même partout : son empreinte suffit. */
	@Test
	void shortensTheContentOfTheGame() throws IOException {
		Names vanilla = Names.of(Set.of("stone", "dirt"));
		ModSheet sheet = sheet(Map.of("minecraft:block", Map.of("minecraft", vanilla)));
		assertEquals(vanilla.summary(), ModSheet.read(sheet.write()).content().names("minecraft:block", "minecraft"));
	}

	@Test
	void shortensTheLongestGroupsOfAHugePack() throws IOException {
		Map<String, Map<String, Names>> registries = new HashMap<>();
		Random random = new Random(1);
		for (int mod = 0; mod < 40; mod++) {
			List<String> names = new ArrayList<>();
			for (int i = 0; i < (mod == 0 ? 5 : 1500); i++) names.add(Long.toString(random.nextLong() & Long.MAX_VALUE, 36));
			registries.computeIfAbsent("minecraft:item", key -> new TreeMap<>()).put("mod" + mod, Names.of(names));
		}
		byte[] card = sheet(registries).write();
		assertTrue(card.length < 1024 * 1024);
		Map<String, Names> read = ModSheet.read(card).content().registries().get("minecraft:item");
		assertEquals(40, read.size());
		assertTrue(read.get("mod0").listed(), "le plus petit reste entier");
		assertTrue(read.values().stream().anyMatch(names -> !names.listed()));
		read.forEach((mod, names) -> assertEquals(registries.get("minecraft:item").get(mod).summary(), names.summary()));
	}

	/** Un seul mod trop gros : il est abrégé, et la fiche part quand même. */
	@Test
	void shortensASingleHugeMod() throws IOException {
		Random random = new Random(2);
		Names huge = Names.of(IntStream.range(0, 40_000).mapToObj(i -> Long.toString(random.nextLong() & Long.MAX_VALUE, 36)).toList());
		Names read = ModSheet.read(sheet(Map.of("minecraft:item", Map.of("huge", huge))).write()).content().names("minecraft:item", "huge");
		assertEquals(huge.summary(), read);
	}

	@Test
	void neverWritesMoreThanTheReaderTakes() throws IOException {
		Map<String, String> owners = new HashMap<>();
		for (int i = 0; i < 5000; i++) owners.put("n" + i, "a");
		List<String> values = IntStream.range(0, 6000).mapToObj(i -> "A" + i).toList();
		SheetMod twice = new SheetMod("a", "A", "1", "", 0, "", List.of(), null, false);
		GameContent content = new GameContent(Map.of(), Set.of(), List.of(), List.of(new Extension("A", "", values), new Extension("B", "", values), new Extension("C", "", values)),
				Set.of(), Set.of(), null, true);
		ModSheet read = ModSheet.read(new ModSheet(ModSheet.Kind.WORLD, "", "1.21.1", 767, List.of(), "neoforge", "1", List.of(twice, twice), owners, content).write());
		assertEquals(4000, read.owners().size());
		assertEquals(1, read.mods().size());
		assertEquals(List.of(6000, 4000, 0), read.content().enums().stream().map(extension -> extension.values().size()).toList());
	}

	private static ModSheet sheet(Map<String, Map<String, Names>> registries) {
		return new ModSheet(ModSheet.Kind.WORLD, "", "1.21.1", 767, List.of(), "fabric", "0.19.3", List.of(), Map.of(),
				GameContent.PLAIN.withRegistries(registries));
	}
}
