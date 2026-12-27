package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import portcraft.mods.ModFiles;
import portcraft.server.ModJar.Kind;
import portcraft.server.Ranges.Match;

class ModPlanRangesTest {
	@TempDir
	Path directory;

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "* | 1.0 | YES", ">=1.2 | 1.2.0 | YES", ">=1.2 | 1.1.9 | NO", ">=1.2 <2 | 1.9 | YES", ">=1.2 <2 | 2.0.0 | NO",
			">=1.2 | 1.2-beta.1 | NO", ">=1.2- | 1.2-beta.1 | YES", "~1.21.1 | 1.21.8 | YES", "~1.21.1 | 1.22 | NO", "^1.2 | 1.9 | YES", "^1.2 | 2.0 | NO",
			"1.21.x | 1.21.8 | YES", "1.21.x | 1.20.1 | NO", "1.x | 1.4 | YES", "1.2.3 | 1.2.3+1.21.1 | YES", "=1.2.3 | 1.2.4 | NO", "1.0-rc.2 | 1.0-rc.10 | NO",
			">1.0-rc.2 | 1.0-rc.10 | YES", ">1.0-alpha | 1.0-beta | YES", "mc1.21-3 | mc1.21-3 | YES", ">=1.2 | mc1.21-3 | UNKNOWN", ">=${version} | 1.0 | UNKNOWN",
			">=1.10.35 | 1.9.40 | NO", ">=0.100.0+1.21 | 0.116.9+1.21.1 | YES", ">=1.2 | '' | UNKNOWN" })
	void readsTheConditionsOfFabric(String condition, String version, Match match) {
		assertEquals(match, Ranges.fabric(condition, version));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "'' | 1.0 | YES", "1.0 | 0.5 | YES", "[1.0] | 1.0 | YES", "[1.0] | 1.0.1 | NO", "[1.2,2) | 1.10 | YES", "[1.2,2) | 2.0 | NO",
			"[1.2,2) | 1.1 | NO", "[1.21,) | 1.21.1 | YES", "(,1.5] | 1.5 | YES", "(,1.5) | 1.5 | NO", "[1,2),[3,4) | 3.5 | YES", "[1,2),[3,4) | 2.5 | NO",
			"[1.0,) | 1.0-beta | NO", "[1.0-beta,) | 1.0 | YES", "[21.1.200,) | 21.1.255 | YES", "[6.0.6-1.21.1,) | 6.0.6+1.21.1 | YES", "[1.0 | 1.0 | UNKNOWN",
			"[1.21-3.1.0c,) | 1.21.1-3.7.1 | YES", "[1.21.1-3.1.0c,) | 1.21.1-3.0 | NO", "[1.0,) | 1.0.0 | YES", "[1.0-rc1,) | 1.0-beta2 | NO",
			"[1.0b2,1.0) | 1.0-beta-2 | YES", "[21.1.247,] | 21.1.255 | YES", "[0,0.8.12-beta.1) | 0.8.12 | NO", "[1.0-1,) | 1.0.1 | YES", "[1.0,) | 1.0-truc | YES",
			"[1.0,) | '' | UNKNOWN", "(,) | '' | YES", "[1.0,1.1,1.2] | 1.0 | UNKNOWN" })
	void readsTheConditionsOfNeoForge(String condition, String version, Match match) {
		assertEquals(match, Ranges.maven(condition, version));
	}

	@Test
	void readsAFabricModAndWhatItContains() {
		byte[] deep = ModFiles.fabric("tout-au-fond", "0.1");
		byte[] inner = ModFiles.jar("META-INF/jars/deep.jar", deep, "fabric.mod.json", ModFiles.sheet("inner", "3.0", "\"provides\":[\"inner_v3\"]"));
		Path file = ModFiles.put(directory, "a.jar", ModFiles.jar("fabric.mod.json", ModFiles.sheet("outer", "1.0+1.21.1", "\"provides\":[\"other\"]",
				"\"jars\":[{\"file\":\"META-INF/jars/inner.jar\"},{\"file\":\"absent.jar\"},7]",
				"\"depends\":{\"lib\":[\">=2\",\"1.5\"],\"minecraft\":\"~1.21\"},\"breaks\":{\"bad\":\"*\"}"), "META-INF/jars/inner.jar", inner,
				"META-INF/jars/ignored.jar", ModFiles.fabric("ignored", "1")));
		ModJar jar = ModJar.read(file, "fabric");
		assertEquals("Mod outer", jar.name());
		assertEquals(Map.of("outer", "1.0+1.21.1"), jar.mods());
		assertEquals(Map.of("outer", "1.0+1.21.1", "other", "1.0+1.21.1", "inner", "3.0", "inner_v3", "3.0", "tout-au-fond", "0.1"), jar.inside());
		assertTrue(jar.has("Inner"));
		assertTrue(jar.has("inner", "3.0"));
		assertFalse(jar.has("inner", "3.1"));

		ModJar.Need lib = jar.needs().getFirst();
		assertEquals(Kind.REQUIRED, lib.kind());
		assertTrue(lib.broken(null));
		assertTrue(lib.broken("1.6"));
		assertFalse(lib.broken("1.5"));
		assertFalse(lib.broken("2.1"));
		assertFalse(lib.broken(""), "version inconnue : ne pas empêcher de jouer");
		ModJar.Need bad = jar.needs().getLast();
		assertEquals(Kind.FORBIDDEN, bad.kind());
		assertFalse(bad.broken(null));
		assertTrue(bad.broken(""));

		assertEquals(Set.of(), ModJar.read(file, "neoforge").mods().keySet(), "ce chargeur ne le lirait pas");
		assertEquals("fabric", ModJar.loader(file));
	}

	@Test
	void readsANeoForgeModAndWhatItContains() {
		byte[] inner = ModFiles.jar("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nImplementation-Version: 4.2\r\n\r\n", "META-INF/neoforge.mods.toml",
				ModFiles.toml("inner", "${file.jarVersion}"));
		Path file = ModFiles.put(directory, "a.jar", ModFiles.jar("META-INF/neoforge.mods.toml",
				ModFiles.toml("outer", "1.0", "lib", "required", "[2,)", "maybe", "optional", "[2,)", "bad", "incompatible", "(,3)", "soso", "discouraged", ""),
				"META-INF/jarjar/metadata.json", "{\"jars\":[{\"path\":\"META-INF/jarjar/inner.jar\"}]}", "META-INF/jarjar/inner.jar", inner));
		ModJar jar = ModJar.read(file, "neoforge");
		assertEquals(Map.of("outer", "1.0", "inner", "4.2"), jar.inside());
		assertEquals(List.of("lib", "maybe", "bad"), jar.needs().stream().map(ModJar.Need::id).toList());
		assertFalse(jar.needs().get(1).broken(null));
		assertTrue(jar.needs().get(1).broken("1.0"));
		assertTrue(jar.needs().get(2).broken("2.9"));
		assertFalse(jar.needs().get(2).broken("3"));
		assertEquals("neoforge", ModJar.loader(file));
	}

	@Test
	void readsAForgeModAndWhatItContains() {
		byte[] inner = ModFiles.jar("META-INF/mods.toml", "modLoader=\"javafml\"\n[[mods]]\nmodId=\"inner\"\nversion=\"4.2\"\n");
		Path file = ModFiles.put(directory, "a.jar", ModFiles.jar("META-INF/mods.toml", "modLoader=\"javafml\"\nclientSideOnly=true\n[[mods]]\nmodId=\"outer\"\nversion=\"1.0\"\n"
				+ "[[dependencies.outer]]\nmodId=\"lib\"\nmandatory=true\nversionRange=\"[2,)\"\n[[dependencies.outer]]\nmodId=\"maybe\"\nmandatory=false\n",
				"META-INF/jarjar/metadata.json", "{\"jars\":[{\"path\":\"META-INF/jarjar/inner.jar\"}]}", "META-INF/jarjar/inner.jar", inner));
		ModJar jar = ModJar.read(file, "forge");
		assertEquals(Map.of("outer", "1.0", "inner", "4.2"), jar.inside());
		assertEquals(List.of(Kind.REQUIRED, Kind.OPTIONAL), jar.needs().stream().map(ModJar.Need::kind).toList());
		assertEquals("forge", ModJar.loader(file));
	}

	@Test
	void readsModsWrittenOnOneLine() {
		String toml = "modLoader = 'javafml'\nmods = [\n\t{ modId = 'donjons', version = '1-v4.4.4', displayName = 'Donjons', description = 'a, b' },\n]\n";
		assertEquals(Map.of("donjons", "1-v4.4.4"), ModJar.read(ModFiles.put(directory, "a.jar", ModFiles.jar("META-INF/neoforge.mods.toml", toml)), "neoforge").mods());
	}

	@Test
	void survivesBadFiles() throws Exception {
		assertFalse(ModJar.isComplete(Files.writeString(directory.resolve("texte.jar"), "bonjour")));
		byte[] good = ModFiles.fabric("a", "1");
		assertFalse(ModJar.isComplete(Files.write(directory.resolve("coupé.jar"), java.util.Arrays.copyOf(good, good.length - 10))));
		assertTrue(ModJar.isComplete(Files.write(directory.resolve("a.jar"), good)));
		assertEquals(Map.of(), ModJar.read(directory.resolve("texte.jar"), "fabric").mods());
		assertEquals(Map.of(), ModJar.read(directory.resolve("absent.jar"), "fabric").mods());
		Path broken = ModFiles.put(directory, "b.jar", ModFiles.jar("fabric.mod.json", "{\"id\":7", "META-INF/neoforge.mods.toml", ""));
		assertEquals(Map.of(), ModJar.read(broken, "fabric").mods());
		assertNull(ModJar.loader(broken), "il accepte les deux");
	}
}
