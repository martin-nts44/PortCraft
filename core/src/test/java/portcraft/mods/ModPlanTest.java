package portcraft.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import portcraft.mods.ModChange.Action;
import portcraft.mods.ModPlan.Problem;
import portcraft.mods.ModPlan.Trouble;
import portcraft.server.ServerException;
import portcraft.server.ServerException.Reason;

class ModPlanTest {
	private static final Map<String, String> PROVIDED = Map.of("minecraft", "1.21.1", "fabricloader", "0.16.0");

	@TempDir
	Path directory;
	private Path mods;
	private Path waiting;

	@BeforeEach
	void prepare() throws IOException {
		mods = Files.createDirectories(directory.resolve("mods"));
		waiting = Files.createDirectories(directory.resolve("attente"));
	}

	private Path mine(String name, String id, String version, String... more) {
		return ModFiles.put(mods, name, ModFiles.fabric(id, version, more));
	}

	private Path ready(String name, String id, String version, String... more) {
		return ModFiles.put(waiting, name, ModFiles.fabric(id, version, more));
	}

	private static ModChange install(String id, Path ready) {
		return new ModChange(Action.INSTALL, id, "Mod " + id, null, ready);
	}

	private static ModChange disable(String id, Path mine) {
		return new ModChange(Action.DISABLE, id, "Mod " + id, mine, null);
	}

	private Reason refusal(ModChange... changes) throws IOException {
		Map<String, String> before = ModFiles.state(mods, waiting);
		Reason reason = assertThrows(ServerException.class, () -> ModPlan.of(List.of(changes), mods, "Alex", "fabric", PROVIDED)).reason();
		assertEquals(before, ModFiles.state(mods, waiting), "un refus ne laisse aucune trace");
		return reason;
	}

	private List<Problem> problems(ModChange... changes) throws IOException {
		List<Problem> problems = ModPlan.problems(List.of(changes), mods, "fabric", PROVIDED);
		if (!problems.isEmpty()) assertEquals(Reason.MODS_CLASH, refusal(changes));
		return problems;
	}

	@Test
	void preparesEachKindOfChange() throws Exception {
		Path a = mine("a.jar", "a", "1");
		Path b = mine("b.jar", "b", "1");
		Path c = mine("c.jar.disabled", "c", "1");
		List<ModChange> changes = List.of(disable("a", a), new ModChange(Action.REPLACE, "b", "§cB", b, ready("b-2.jar", "b", "2")),
				new ModChange(Action.ENABLE, "c", "C", c, null), install("d", ready("d.jar", "d", "1")));
		Map<String, String> before = ModFiles.state(mods, waiting);
		ModPlan plan = ModPlan.of(changes, mods, "Alex");
		assertEquals(List.of("a.jar > a.jar.disabled", "b.jar > b.jar.disabled", "b-2.jar > b-2.jar", "c.jar.disabled > c.jar", "d.jar > d.jar"),
				plan.moves().stream().map(move -> move.from().getFileName() + " > " + move.to().getFileName()).toList());
		assertEquals("B", plan.moves().get(1).name());
		assertTrue(plan.moves().stream().allMatch(move -> move.to().getParent().equals(mods)));
		assertEquals(before, ModFiles.state(mods, waiting), "rien ne bouge avant la fin du jeu");
	}

	@Test
	void neverTakesTheNameOfAnotherFile() throws Exception {
		mine("A.jar.disabled", "vieux", "1");
		Path a = mine("a.jar", "a", "1");
		ModPlan plan = ModPlan.of(List.of(new ModChange(Action.REPLACE, "a", "A", a, ready("a.jar", "a", "2"))), mods, "Alex");
		assertEquals(List.of("a (2).jar.disabled", "a (2).jar"), plan.moves().stream().map(move -> move.to().getFileName().toString()).toList());
	}

	@Test
	void neverTouchesPortcraftNorTheLoader() throws Exception {
		Path portcraft = mine("autre-nom.jar", "portcraft", "1.3.0");
		assertEquals(Reason.FILES, refusal(disable("portcraft", portcraft)));
		// Le nom annoncé ne compte pas : c'est le fichier qui est lu.
		assertEquals(Reason.FILES, refusal(disable("innocent", portcraft)));
		Path carrier = ModFiles.put(mods, "c.jar", ModFiles.jar("fabric.mod.json", ModFiles.sheet("carrier", "1", "\"jars\":[{\"file\":\"p.jar\"}]"), "p.jar",
				ModFiles.fabric("portcraft", "1")));
		assertEquals(Reason.FILES, refusal(disable("carrier", carrier)));
		assertEquals(Reason.FILES, refusal(install("portcraft", ready("p.jar", "portcraft", "9"))));
		assertEquals(Reason.FILES, refusal(install("fabricloader", ready("l.jar", "fabricloader", "9"))));
		assertTrue(ModPlan.untouchable("NeoForge"));
	}

	@Test
	void refusesFilesThatAreNotWhatWasSaid() throws Exception {
		Path a = mine("a.jar", "a", "1");
		assertEquals(Reason.FILES, refusal(disable("b", a)), "un autre mod");
		assertEquals(Reason.FILES, refusal(disable("a", ready("a.jar", "a", "1"))), "hors du dossier");
		assertEquals(Reason.FILES, refusal(disable("a", null)));
		assertEquals(Reason.FILES, refusal(install("a", mods.resolve("absent.jar"))));
		assertEquals(Reason.FILES, refusal(install("x", ready("y.jar", "y", "1"))), "un autre mod que celui annoncé");
		assertEquals(Reason.FILES, refusal(install("n", ModFiles.put(waiting, "n.jar", ModFiles.neoforge("n", "1")))), "un autre chargeur");
		assertEquals(Reason.FILES, refusal(install("z", ModFiles.put(waiting, "z.txt", ModFiles.fabric("z", "1")))));
		assertEquals(Reason.FILES, refusal(disable("a", a), disable("a", a)), "deux fois le même");
		for (String name : List.of("..jar", ".a.jar", "a..b.jar", "con.x.jar", "a\u202eb.jar", "a/b.jar", "a:b.jar", " a.jar", "a.zip")) {
			assertTrue(!ModPlan.safe(name), name);
		}
		for (String name : List.of("a.jar", "mod-1.2.3+1.21.1 (1).jar", "[Fabric] é.JAR")) assertTrue(ModPlan.safe(name), name);
		assertThrows(ServerException.class, () -> ModPlan.of(List.of(), directory.resolve("absent"), "Alex"));
	}

	@Test
	void seesWhatWouldKeepTheGameFromStarting() throws Exception {
		Path lib = mine("lib.jar", "lib", "1.0");
		mine("user.jar", "user", "1", "\"depends\":{\"lib\":\">=1 <2\",\"minecraft\":\"*\",\"java\":\">=21\"}");
		assertEquals(List.of(new Problem(Trouble.NEEDS, "user", "Mod user", "lib")), problems(disable("lib", lib)));
		assertEquals(List.of(new Problem(Trouble.WRONG_VERSION, "user", "Mod user", "lib")),
				problems(new ModChange(Action.REPLACE, "lib", "Lib", lib, ready("lib-2.jar", "lib", "2.0"))));
		assertEquals(List.of(), problems(new ModChange(Action.REPLACE, "lib", "Lib", lib, ready("lib-15.jar", "lib", "1.5"))));
		assertEquals(List.of(new Problem(Trouble.TWICE, "lib", "Mod lib", "lib")), problems(install("lib", ready("lib-16.jar", "lib", "1.6"))));

		assertEquals(List.of(new Problem(Trouble.NEEDS, "new", "Mod new", "other")), problems(install("new", ready("n.jar", "new", "1", "\"depends\":{\"other\":\"*\"}"))));
		assertEquals(List.of(new Problem(Trouble.CLASH, "angry", "Mod angry", "user")),
				problems(install("angry", ready("angry.jar", "angry", "1", "\"breaks\":{\"user\":\"*\"}"))));
		assertEquals(List.of(new Problem(Trouble.WRONG_VERSION, "late", "Mod late", "fabricloader")),
				problems(install("late", ready("late.jar", "late", "1", "\"depends\":{\"fabricloader\":\">=0.17\"}"))));
		// Ce dont il a besoin arrive avec lui, ou dans un autre fichier.
		ModChange both = install("other", ModFiles.put(waiting, "o.jar",
				ModFiles.jar("fabric.mod.json", ModFiles.sheet("big", "1", "\"jars\":[{\"file\":\"i.jar\"}]"), "i.jar", ModFiles.fabric("other", "1"))));
		assertEquals(List.of(), problems(install("new", waiting.resolve("n.jar")), both));
	}

	@Test
	void doesNotBlameTheChangesForWhatWasAlreadyWrong() throws Exception {
		mine("user.jar", "user", "1", "\"depends\":{\"fourni-par-le-lanceur\":\"*\"}");
		assertEquals(List.of(), problems(install("new", ready("n.jar", "new", "1"))));
	}

	@Test
	void followsTheRulesOfNeoForge() throws Exception {
		Path lib = ModFiles.put(mods, "lib.jar", ModFiles.neoforge("lib", "1.0"));
		ModFiles.put(mods, "user.jar", ModFiles.neoforge("user", "1", "lib", "required", "[1,2)", "neoforge", "required", "[21.1,)"));
		// Le chargeur est deviné d'après le dossier.
		assertEquals(Reason.MODS_CLASH, assertThrows(ServerException.class, () -> ModPlan.of(List.of(disable("lib", lib)), mods, "Alex")).reason());
		assertEquals(1, ModPlan.of(List.of(install("n", ModFiles.put(waiting, "n.jar", ModFiles.neoforge("n", "1")))), mods, "Alex").moves().size());
	}

	@Test
	void installsAModThatIsOnlyABox() throws Exception {
		ModFiles.put(mods, "user.jar", ModFiles.neoforge("user", "1", "kotlinforforge", "required", "[5,)"));
		Path box = ModFiles.put(waiting, "kotlinforforge-5-all.jar", ModFiles.jar("META-INF/jarjar/metadata.json",
				"{\"jars\":[{\"identifier\":{\"group\":\"g\",\"artifact\":\"kff\"},\"version\":{\"range\":\"[5,)\",\"artifactVersion\":\"5.14.0\"},\"path\":\"META-INF/jarjar/kff.jar\"}]}",
				"META-INF/jarjar/kff.jar", ModFiles.neoforge("kotlinforforge", "5.14.0")));
		assertEquals(List.of(), ModPlan.problems(List.of(install("kotlinforforge", box)), mods, "neoforge", Map.of()));
		assertEquals(1, ModPlan.of(List.of(install("kotlinforforge", box)), mods, "Alex", "neoforge", Map.of()).moves().size());
		assertThrows(ServerException.class, () -> ModPlan.of(List.of(install("autre", box)), mods, "Alex", "neoforge", Map.of()));
	}

	@Test
	void acceptsWhatNeoForgeAccepts() throws Exception {
		Map<String, String> game = Map.of("minecraft", "1.21.1", "neoforge", "21.1.269");
		ModChange old = install("jei", ModFiles.put(waiting, "jei.jar", ModFiles.neoforge("jei", "19", "minecraft", "required", "[1.21,1.21.1)")));
		assertEquals(List.of(), ModPlan.problems(List.of(old), mods, "neoforge", game));
		ModChange other = install("neuf", ModFiles.put(waiting, "neuf.jar", ModFiles.neoforge("neuf", "1", "minecraft", "required", "[1.21.4,)")));
		assertEquals(List.of(new Problem(Trouble.WRONG_VERSION, "neuf", "Mod neuf", "minecraft")), ModPlan.problems(List.of(other), mods, "neoforge", game));
		assertEquals(1, ModPlan.problems(List.of(old), mods, "neoforge", Map.of("minecraft", "1.21.4", "neoforge", "21.4.1")).size());
	}

	@Test
	void letsNeoForgeUseFabricModsWithConnector() throws Exception {
		ModFiles.put(mods, "a.jar", ModFiles.neoforge("a", "1"));
		ModChange fabric = install("tissu", ready("tissu.jar", "tissu", "1", "\"depends\":{\"fabric-api\":\"*\"}"));
		assertEquals(List.of(new Problem(Trouble.NEEDS, "tissu", "Mod tissu", "connector")), ModPlan.problems(List.of(fabric), mods, "neoforge", Map.of()));
		ModFiles.put(mods, "connector.jar", ModFiles.neoforge("connector", "2.0"));
		assertEquals(List.of(), ModPlan.problems(List.of(fabric), mods, "neoforge", Map.of()));
	}

	@Test
	void turnsADifferenceIntoAChange() {
		SheetMod host = new SheetMod("a", "A", "2", "piege/../x.jar", 1, "", List.of(), null, false);
		LocalMod here = new LocalMod("a", "A", "1", mods.resolve("a.jar"), true);
		LocalMod inside = new LocalMod("a", "A", "1", null, true);
		Path ready = waiting.resolve("a.jar");
		assertEquals(new ModChange(Action.INSTALL, "a", "A", null, ready), ModPlan.change(new Finding(Finding.Kind.MISSING, true, host, null), ready));
		assertEquals(new ModChange(Action.REPLACE, "a", "A", here.file(), ready), ModPlan.change(new Finding(Finding.Kind.OTHER_VERSION, true, host, here), ready));
		assertEquals(new ModChange(Action.INSTALL, "a", "A", null, ready), ModPlan.change(new Finding(Finding.Kind.OTHER_VERSION, true, host, inside), ready));
		assertEquals(new ModChange(Action.ENABLE, "a", "A", here.file(), null), ModPlan.change(new Finding(Finding.Kind.DISABLED, true, host, here), null));
		assertEquals(new ModChange(Action.DISABLE, "a", "A", here.file(), null), ModPlan.change(new Finding(Finding.Kind.EXTRA, true, null, here), null));
		// Un mod conseillé, déjà là : l'activer s'il a la bonne version, le remplacer sinon.
		LocalMod asleep = new LocalMod("a", "A", "2", mods.resolve("a.jar.disabled"), false);
		LocalMod old = new LocalMod("a", "A", "1", mods.resolve("a.jar.disabled"), false);
		assertEquals(new ModChange(Action.ENABLE, "a", "A", asleep.file(), null), ModPlan.change(new Finding(Finding.Kind.ADVISED, false, host, asleep), null));
		assertEquals(new ModChange(Action.REPLACE, "a", "A", old.file(), ready), ModPlan.change(new Finding(Finding.Kind.ADVISED, false, host, old), ready));
		assertEquals(new ModChange(Action.INSTALL, "a", "A", null, ready), ModPlan.change(new Finding(Finding.Kind.ADVISED, false, host, null), ready));
		assertNull(ModPlan.change(new Finding(Finding.Kind.EXTRA, true, null, inside), null));
		assertNull(ModPlan.change(new Finding(Finding.Kind.MISSING, true, host, null), null));
		assertNull(ModPlan.change(new Finding(Finding.Kind.SETTINGS, true, host, here), ready));
	}
}
