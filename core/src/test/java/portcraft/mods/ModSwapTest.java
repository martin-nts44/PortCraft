package portcraft.mods;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import portcraft.agent.AgentJar;
import portcraft.agent.ModSwap;
import portcraft.mods.ModChange.Action;
import portcraft.mods.ModJournal.Cause;
import portcraft.mods.ModJournal.State;
import portcraft.server.RunningServer;
import portcraft.server.ServerException;
import portcraft.server.ServerException.Reason;

/** Le programme séparé, lancé pour de vrai, avec de faux jeux qui tiennent leurs mods ouverts. */
class ModSwapTest {
	private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");

	@TempDir
	Path directory;
	private Path mods;
	private Path work;
	private Path waiting;
	private final List<Process> started = new ArrayList<>();

	@BeforeEach
	void prepare() {
		// Un nom que Windows et Java lisent mal si on ne fait pas attention.
		Path game = directory.resolve("Mon jeu é (1) %09");
		mods = game.resolve("mods");
		work = game.resolve("portcraft/mods-ami");
		waiting = ModPlan.waiting(work);
		ModFiles.put(mods, "off.jar", ModFiles.fabric("off", "1.0"));
		ModFiles.put(mods, "old.jar", ModFiles.fabric("lib", "1.0"));
		ModFiles.put(mods, "here.jar.disabled", ModFiles.fabric("here", "1.0"));
		ModFiles.put(mods, "kept.jar", ModFiles.fabric("kept", "1.0"));
		ModFiles.put(waiting, "new.jar", ModFiles.fabric("new", "1.0"));
		ModFiles.put(waiting, "lib-2.jar", ModFiles.fabric("lib", "2.0"));
	}

	@AfterEach
	void stop() throws Exception {
		for (Process process : started) {
			process.destroyForcibly();
			process.waitFor(5, TimeUnit.SECONDS);
		}
	}

	private ModPlan plan() throws IOException {
		return ModPlan.of(List.of(new ModChange(Action.DISABLE, "off", "Off", mods.resolve("off.jar"), null),
				new ModChange(Action.REPLACE, "lib", "Lib", mods.resolve("old.jar"), waiting.resolve("lib-2.jar")),
				new ModChange(Action.ENABLE, "here", "Here", mods.resolve("here.jar.disabled"), null),
				new ModChange(Action.INSTALL, "new", "New", null, waiting.resolve("new.jar"))), mods, "Alex");
	}

	private static final List<String> CHANGED = List.of("mods/here.jar", "mods/kept.jar", "mods/lib-2.jar", "mods/new.jar", "mods/off.jar.disabled",
			"mods/old.jar.disabled");

	private Process game(Path held, boolean portcraft) throws IOException {
		List<String> command = new ArrayList<>(List.of(RunningServer.java().toString(), "-Xmx32m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-cp",
				System.getProperty("java.class.path"), FakeGame.class.getName(), held.toString()));
		if (portcraft) command.add(work.toString());
		Process game = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
		started.add(game);
		assertEquals("ouvert", game.inputReader().readLine());
		return game;
	}

	private static void tell(Process game, String what) throws IOException {
		game.getOutputStream().write(what.getBytes());
		game.getOutputStream().flush();
	}

	private Process swap(ModPlan plan, ProcessHandle game, int patience) throws IOException {
		Process swap = plan.start(RunningServer.java(), work, "-", game, List.of("-Dportcraft.patience=" + patience, "-Dportcraft.patience.game=5000"));
		started.add(swap);
		return swap;
	}

	private static void ends(Process process) throws InterruptedException {
		assertTrue(process.waitFor(10, TimeUnit.SECONDS), "le programme ne finit pas");
	}

	@ParameterizedTest
	@ValueSource(strings = { "f", "p" })
	void changesEverythingOnceTheGameIsClosedOrCrashed(String end) throws Exception {
		Map<String, String> before = ModFiles.state(mods, waiting);
		Process game = game(mods.resolve("off.jar"), true);
		Process swap = swap(plan(), game.toHandle(), 3000);
		assertFalse(swap.waitFor(400, TimeUnit.MILLISECONDS), "il attend la fin du jeu");
		assertEquals(before, ModFiles.state(mods, waiting));
		tell(game, end);
		ends(swap);

		assertEquals(CHANGED, List.copyOf(ModFiles.state(mods, waiting).keySet()));
		assertFalse(Files.exists(repair()));
		ModJournal journal = ModJournal.last(work);
		assertEquals(State.DONE, journal.state());
		assertEquals("Alex", journal.friend());
		assertTrue(journal.isOpen());
	}

	/** Une mise à jour : le seul cas où Portcraft touche à son propre jar, et il doit être sûr du nouveau. */
	@Test
	void replacesPortcraftItself() throws Exception {
		Path mine = ModFiles.put(mods, "portcraft-1.4.0.jar", ModFiles.fabric("portcraft", "1.4.0"));
		Path next = ModFiles.put(waiting, "portcraft-1.5.0.jar", ModFiles.fabric("portcraft", "1.5.0"));
		Path other = ModFiles.put(waiting, "faux.jar", ModFiles.fabric("autre", "1.5.0"));
		Path elsewhere = ModFiles.put(directory.resolve("lanceur"), "portcraft-1.4.0.jar", ModFiles.fabric("portcraft", "1.4.0"));
		Map<String, String> before = ModFiles.state(mods, waiting);
		for (Path[] wrong : new Path[][] { { mine, other }, { mods.resolve("kept.jar"), next }, { elsewhere, next } }) {
			assertThrows(ServerException.class, () -> ModPlan.update(wrong[0], wrong[1], "1.5.0", mods, "fabric", Map.of()));
		}
		assertThrows(ServerException.class, () -> ModPlan.update(mine, next, "1.6.0", mods, "fabric", Map.of()), "pas la version annoncée");
		assertEquals(before, ModFiles.state(mods, waiting));

		ModPlan plan = ModPlan.update(mine, next, "1.5.0", mods, "fabric", Map.of());
		Process game = game(mine, true);
		Process swap = swap(plan, game.toHandle(), 3000);
		assertFalse(swap.waitFor(400, TimeUnit.MILLISECONDS), "il attend la fin du jeu");
		tell(game, "f");
		ends(swap);
		assertTrue(Files.exists(mods.resolve("portcraft-1.5.0.jar")));
		assertFalse(Files.exists(mine));
		ModJournal journal = ModJournal.last(work);
		assertEquals(State.DONE, journal.state());
		assertTrue(Files.exists(mods.resolve("portcraft-1.4.0.jar.disabled")), "l'ancienne reste là tant que la nouvelle n'a pas démarré");
		journal.dropReplaced();
		assertEquals(List.of("mods/here.jar.disabled", "mods/kept.jar", "mods/off.jar", "mods/old.jar", "mods/portcraft-1.5.0.jar"),
				List.copyOf(ModFiles.state(mods).keySet()));
	}

	@Test
	void waitsForEveryGameThatUsesTheseMods() throws Exception {
		Process game = game(mods.resolve("kept.jar"), true);
		Process other = game(mods.resolve("kept.jar"), true);
		Process swap = swap(plan(), game.toHandle(), 3000);
		tell(game, "f");
		assertFalse(swap.waitFor(700, TimeUnit.MILLISECONDS), "un autre jeu est ouvert");
		assertTrue(Files.exists(mods.resolve("off.jar")));
		// Le joueur relance le premier jeu : le launcher n'y est pour rien, et il n'y a pas encore de résultat à montrer.
		ModJournal waits = ModJournal.last(work);
		assertEquals(State.WAITING, waits.state());
		assertFalse(waits.isNew());
		waits.seen();
		tell(other, "f");
		ends(swap);
		assertEquals(CHANGED, List.copyOf(ModFiles.state(mods, waiting).keySet()));
		assertEquals(State.DONE, ModJournal.last(work).state());
		assertTrue(ModJournal.last(work).isNew(), "le résultat reste à montrer");
	}

	@Test
	void saysWhenTheProgramWasStopped() throws Exception {
		Process game = game(mods.resolve("kept.jar"), true);
		Process swap = swap(plan(), game.toHandle(), 1000);
		assertEquals(State.WAITING, ModJournal.last(work).state());
		swap.destroyForcibly().waitFor();
		assertEquals(State.NOT_RUN, ModJournal.last(work).state());
		assertTrue(ModJournal.last(work).isNew());
	}

	@Test
	void aFileInUsePutsEverythingBack() throws Exception {
		assumeTrue(WINDOWS, "ailleurs, un fichier ouvert se déplace");
		Map<String, String> before = ModFiles.state(mods, waiting);
		Process game = game(mods.resolve("kept.jar"), true);
		// Sans Portcraft, ce second jeu ne prévient pas.
		game(mods.resolve("here.jar.disabled"), false);
		Process swap = swap(plan(), game.toHandle(), 300);
		tell(game, "f");
		ends(swap);
		assertEquals(before, ModFiles.state(mods, waiting));
		ModJournal journal = ModJournal.last(work);
		assertEquals(State.NOT_DONE, journal.state());
		assertEquals(Cause.BUSY, journal.cause());
		assertFalse(journal.isOpen());
	}

	@Test
	void waitsForAFileInUseForAWhile() throws Exception {
		Process game = game(mods.resolve("kept.jar"), false);
		Process antivirus = game(mods.resolve("off.jar"), false);
		Process swap = swap(plan(), game.toHandle(), 5000);
		tell(game, "f");
		assertFalse(swap.waitFor(WINDOWS ? 700 : 0, TimeUnit.MILLISECONDS));
		tell(antivirus, "f");
		ends(swap);
		assertEquals(State.DONE, ModJournal.last(work).state());
	}

	@Test
	void anInterruptedChangeIsPutBackThenCanBeMadeAgain() throws Exception {
		assumeTrue(WINDOWS, "ailleurs, rien ne retient le programme au milieu");
		Map<String, String> before = ModFiles.state(mods, waiting);
		Process game = game(mods.resolve("kept.jar"), true);
		Process holder = game(mods.resolve("here.jar.disabled"), false);
		Process swap = swap(plan(), game.toHandle(), 20_000);
		tell(game, "f");
		for (int i = 0; i < 100 && Files.exists(mods.resolve("off.jar")); i++) Thread.sleep(50);
		assertFalse(Files.exists(mods.resolve("off.jar")), "le changement a commencé");
		swap.destroyForcibly().waitFor();
		tell(holder, "f");
		holder.waitFor();

		ModJournal half = ModJournal.last(work);
		assertEquals(State.HALF_DONE, half.state());
		// Rien d'autre ne peut commencer avant.
		assertEquals(Reason.MODS_HALF_DONE, assertThrows(ServerException.class, () -> ModJournal.next(work)).reason());
		assertEquals(Reason.MODS_HALF_DONE, assertThrows(ServerException.class, () -> half.undo(Map.of())).reason());
		half.seen();
		assertTrue(ModJournal.last(work).isNew(), "il revient à chaque lancement, jusqu'à ce qu'il soit fini");
		ends(swap(half.retry(Map.of()), game.toHandle(), 3000));
		assertEquals(before, ModFiles.state(mods, waiting));
		ModJournal back = ModJournal.last(work);
		assertEquals(State.NOT_DONE, back.state());
		assertEquals(Cause.INTERRUPTED, back.cause());
		assertTrue(back.isNew(), "la fin de l'histoire est montrée aussi");

		ends(swap(back.retry(Map.of()), game.toHandle(), 3000));
		assertEquals(CHANGED, List.copyOf(ModFiles.state(mods, waiting).keySet()));
	}

	@Test
	void givesUpIfTheGameStaysOpen() throws Exception {
		Map<String, String> before = ModFiles.state(mods, waiting);
		Process game = game(mods.resolve("kept.jar"), true);
		Process swap = plan().start(RunningServer.java(), work, "-", game.toHandle(), List.of("-Dportcraft.patience.game=100"));
		started.add(swap);
		ends(swap);
		assertEquals(before, ModFiles.state(mods, waiting));
		assertEquals(Cause.GAME_OPEN, ModJournal.last(work).cause());
	}

	@Test
	void doesNothingOnceThePlayerHasGivenUp() throws Exception {
		Map<String, String> before = ModFiles.state(mods, waiting);
		Process game = game(mods.resolve("kept.jar"), true);
		ModPlan plan = plan();
		plan.cancel();
		Process swap = swap(plan, game.toHandle(), 1000);
		plan.cancel();
		ends(swap);
		assertTrue(game.isAlive(), "il s'arrête sans attendre la fin du jeu");
		assertEquals(Cause.CANCELLED, ModJournal.last(work).cause());

		// Même si le jeu se ferme tout de suite après.
		ModPlan again = plan();
		swap = swap(again, game.toHandle(), 1000);
		again.cancel();
		tell(game, "f");
		ends(swap);
		assertEquals(before, ModFiles.state(mods, waiting));
		assertFalse(ModJournal.last(work).isNew(), "le joueur le sait déjà");
		assertFalse(Files.exists(repair()));
	}

	@Test
	void givingUpDoesNotForgetAnInterruptedChange() throws Exception {
		ModPlan plan = plan();
		Path file = write(plan);
		List<Step> steps = steps(plan, file);
		for (Step step : steps.subList(0, steps.indexOf(new Step(file, "PLACING")))) step.run();
		Process game = game(mods.resolve("kept.jar"), true);
		ModPlan retry = ModJournal.last(work).retry(Map.of());
		Process swap = swap(retry, game.toHandle(), 1000);
		retry.cancel();
		assertEquals(State.HALF_DONE, ModJournal.last(work).state());
		tell(game, "f");
		ends(swap);
		assertEquals(Cause.INTERRUPTED, ModJournal.last(work).cause());
		assertTrue(Files.exists(mods.resolve("off.jar")));
	}

	/** Refait à la main les mêmes gestes que le programme, s'arrête après chacun d'eux, puis relance le programme. */
	@Test
	void neverStaysHalfDoneWhereverItIsCut() throws Exception {
		Map<String, String> before = ModFiles.state(mods, waiting);
		ModPlan plan = plan();
		List<Path> cleaned = List.of(mods, waiting);
		boolean finished = false;
		int cuts = 0;
		for (int cut = 0; !finished; cut++) {
			Path file = write(plan);
			List<Step> steps = steps(plan, file);
			for (Step step : steps.subList(0, Math.min(cut, steps.size()))) step.run();
			finished = cut >= steps.size();
			String state = new ModSwap(file).run();
			Map<String, String> after = ModFiles.state(mods, waiting);
			if (state.equals(ModSwap.DONE)) {
				assertEquals(CHANGED, List.copyOf(after.keySet()), "coupé après " + cut);
				// Le retour en arrière, coupé lui aussi, doit tout remettre.
				Path back = write(ModJournal.last(work).undo(Map.of()));
				List<Step> backSteps = steps(ModJournal.last(work).retry(Map.of()), back);
				for (Step step : backSteps.subList(0, Math.min(cut, backSteps.size()))) step.run();
				state = new ModSwap(back).run();
				if (!state.equals(ModSwap.DONE)) assertEquals(ModSwap.DONE, new ModSwap(write(ModJournal.last(work).undo(Map.of()))).run());
			}
			assertEquals(before, ModFiles.state(cleaned.toArray(Path[]::new)), "coupé après " + cut);
			cuts++;
		}
		assertTrue(cuts > 15, "assez de coupures essayées : " + cuts);
	}

	/** Pareil, coupé pendant qu'il remettait tout. */
	@Test
	void canBeCutWhilePuttingThingsBack() throws Exception {
		Map<String, String> before = ModFiles.state(mods, waiting);
		ModPlan plan = plan();
		int moves = plan.moves().size();
		for (int cut = 0; cut <= 2 * moves + 1; cut++) {
			Path file = write(plan);
			List<Step> steps = steps(plan, file);
			// Tout est à sa place, mais ce n'est pas noté : on revient alors sur chaque geste, dans l'ordre inverse.
			int copies = (int) plan.moves().stream().filter(move -> !move.from().getParent().equals(move.to().getParent())).count();
			List<Step> done = steps.subList(0, copies + 1 + moves + 1 + moves - 1);
			for (Step step : done) step.run();
			List<Step> back = new ArrayList<>();
			for (int i = done.size() - 1; i >= copies + 1 + moves + 1; i--) back.add(done.get(i).inverse());
			back.add(new Step(file, "BACK"));
			for (int i = copies + moves; i >= copies + 1; i--) back.add(done.get(i).inverse());
			for (Step step : back.subList(0, Math.min(cut, back.size()))) step.run();
			assertEquals(ModSwap.RESTORED, new ModSwap(file).run(), "coupé après " + cut);
			assertEquals(before, ModFiles.state(mods, waiting), "coupé après " + cut);
		}
	}

	/** Coupé juste avant la fin, puis le joueur touche à ses mods avant que Portcraft ne reprenne. */
	@Test
	void neverTouchesWhatThePlayerPutThereAfterACut() throws Exception {
		ModPlan plan = plan();
		Path file = write(plan);
		List<Step> steps = steps(plan, file);
		int placing = steps.indexOf(new Step(file, "PLACING"));
		// Tout est posé sauf le dernier, « new.jar ».
		for (Step step : steps.subList(0, placing + plan.moves().size())) step.run();
		byte[] update = ModFiles.fabric("lib", "3.0");
		Files.write(mods.resolve("lib-2.jar"), update);
		byte[] restored = ModFiles.fabric("off", "2.0");
		Files.write(mods.resolve("off.jar"), restored);
		Files.delete(mods.resolve("here.jar"));

		assertEquals(ModSwap.RESTORED, new ModSwap(file).run(), "rien ne reste bloqué");
		assertArrayEquals(update, Files.readAllBytes(mods.resolve("lib-2.jar")));
		assertArrayEquals(restored, Files.readAllBytes(mods.resolve("off.jar")));
		assertArrayEquals(ModFiles.fabric("off", "1.0"), Files.readAllBytes(mods.resolve("off (portcraft-1).jar.disabled")), "le sien est gardé, éteint");
		assertArrayEquals(ModFiles.fabric("lib", "1.0"), Files.readAllBytes(mods.resolve("old.jar")));
		assertEquals(List.of("attente/lib-2.jar", "attente/new.jar", "mods/kept.jar", "mods/lib-2.jar", "mods/off (portcraft-1).jar.disabled", "mods/off.jar", "mods/old.jar"),
				List.copyOf(ModFiles.state(mods, waiting).keySet()));
		ModJournal journal = ModJournal.last(work);
		assertEquals(State.NOT_DONE, journal.state());
		assertTrue(journal.lost().containsAll(List.of("Off", "Lib", "Here")), journal.lost().toString());
		assertEquals(2, ModJournal.next(work), "un autre changement peut commencer");
	}

	@Test
	void triesAgainLaterWhenAFileBlocksTheWayBack() throws Exception {
		assumeTrue(WINDOWS, "ailleurs, un verrou n'empêche pas de lire");
		Map<String, String> before = ModFiles.state(mods, waiting);
		ModPlan plan = plan();
		List<Step> steps = steps(plan, write(plan));
		int placing = steps.indexOf(new Step(ModSwap.plan(work, 1), "PLACING"));
		for (Step step : steps.subList(0, placing + plan.moves().size())) step.run();
		ProcessHandle closed = game(mods.resolve("kept.jar"), false).destroyForcibly().toHandle();
		try (FileChannel held = FileChannel.open(mods.resolve("here.jar"), java.nio.file.StandardOpenOption.WRITE)) {
			assertNotNull(held.lock());
			ends(swap(ModJournal.last(work).retry(Map.of()), closed, 300));
			ModJournal stuck = ModJournal.last(work);
			assertEquals(State.HALF_DONE, stuck.state());
			assertEquals(List.of("Here"), stuck.lost());
		}
		ends(swap(ModJournal.last(work).retry(Map.of()), closed, 3000));
		assertEquals(State.NOT_DONE, ModJournal.last(work).state());
		assertEquals(before, ModFiles.state(mods, waiting));
	}

	@Test
	void theWindowWaitsUntilTheGameHasReallyStarted() throws Exception {
		ModSwap swap = new ModSwap(write(plan()));
		assertEquals(ModSwap.DONE, swap.run());
		Method useful = ModSwap.class.getDeclaredMethod("useful");
		useful.setAccessible(true);
		assertEquals(true, useful.invoke(swap));
		Process game = game(mods.resolve("kept.jar"), true);
		assertEquals(false, useful.invoke(swap), "cachée pendant le chargement");
		game.destroyForcibly().waitFor();
		assertEquals(true, useful.invoke(swap), "le jeu a planté avant l'écran titre : elle revient");
		ModJournal.gameReady(work);
		org.junit.jupiter.api.Assertions.assertNull(useful.invoke(swap), "le jeu a démarré");
	}

	private Path repair() {
		return mods.resolveSibling(ModSwap.REPAIR + ".cmd");
	}

	@Test
	void aFileBesideTheModsRepairsWithoutTheGame() throws Exception {
		assumeTrue(WINDOWS, "ailleurs, rien ne retient le programme au milieu");
		Map<String, String> before = ModFiles.state(mods, waiting);
		ProcessHandle closed = game(mods.resolve("kept.jar"), false).destroyForcibly().toHandle();
		Process holder = game(mods.resolve("here.jar.disabled"), false);
		Process swap = swap(plan(), closed, 20_000);
		for (int i = 0; i < 100 && Files.exists(mods.resolve("off.jar")); i++) Thread.sleep(50);
		swap.destroyForcibly().waitFor();
		holder.destroyForcibly().waitFor();
		assertTrue(Files.exists(repair()), "écrit avant le premier renommage");
		// Un jeu resté ouvert ne doit pas faire oublier un changement coupé.
		Process game = game(mods.resolve("kept.jar"), true);
		Process retry = ModJournal.last(work).retry(Map.of()).start(RunningServer.java(), work, "-", game.toHandle(), List.of("-Dportcraft.patience.game=100"));
		started.add(retry);
		ends(retry);
		assertEquals(State.HALF_DONE, ModJournal.last(work).state());
		game.destroyForcibly().waitFor();

		Process file = new ProcessBuilder(repair().toString()).start();
		started.add(file);

		for (int i = 0; i < 100 && ModJournal.last(work).state() == State.HALF_DONE; i++) Thread.sleep(50);

		assertEquals(State.NOT_DONE, ModJournal.last(work).state());
		assertEquals(before, ModFiles.state(mods, waiting));
		assertFalse(Files.exists(repair()), "retiré quand tout va bien");
	}

	@Test
	void worksInAFolderThatWindowsCannotSpell() throws Exception {
		ProcessHandle closed = game(mods.resolve("kept.jar"), false).destroyForcibly().toHandle();
		Path other = directory.resolve("Łukasz 日本");
		mods = other.resolve("mods");
		work = other.resolve("portcraft/mods-ami");
		ModFiles.put(mods, "日本.jar", ModFiles.fabric("off", "1.0"));
		ends(swap(ModPlan.of(List.of(new ModChange(Action.DISABLE, "off", "Off", mods.resolve("日本.jar"), null)), mods, "Alex"), closed, 1000));
		assertEquals(State.DONE, ModJournal.last(work).state());
		assertTrue(Files.exists(mods.resolve("日本.jar.disabled")));
	}

	@Test
	void acceptsReadOnlyFiles() throws Exception {
		Map<String, String> before = ModFiles.state(mods, waiting);
		for (Path file : List.of(waiting.resolve("new.jar"), waiting.resolve("lib-2.jar"), mods.resolve("off.jar"))) assertTrue(file.toFile().setReadOnly());
		assertEquals(ModSwap.DONE, new ModSwap(write(plan())).run());
		assertEquals(CHANGED, List.copyOf(ModFiles.state(mods, waiting).keySet()));
		assertEquals(ModSwap.DONE, new ModSwap(write(ModJournal.last(work).undo(Map.of()))).run());
		assertEquals(before, ModFiles.state(mods, waiting));
		for (Path file : ModPlan.files(mods)) file.toFile().setWritable(true);
	}

	@Test
	void doesNothingWhenItCannotKnowWhereItWas() throws Exception {
		assumeTrue(WINDOWS, "ailleurs, un verrou n'empêche pas de lire");
		ModPlan plan = plan();
		Path file = write(plan);
		List<Step> steps = steps(plan, file);
		for (Step step : steps.subList(0, steps.indexOf(new Step(file, "PLACING")))) step.run();
		Map<String, String> half = ModFiles.state(mods, waiting);
		try (FileChannel held = FileChannel.open(ModSwap.sibling(file, ModSwap.STEPS), java.nio.file.StandardOpenOption.WRITE)) {
			assertNotNull(held.lock());
			assertEquals(ModSwap.BROKEN, new ModSwap(file).run());
			assertEquals(half, ModFiles.state(mods, waiting), "rien n'est touché");
		}
		assertEquals(State.HALF_DONE, ModJournal.last(work).state());
		assertEquals(ModSwap.RESTORED, new ModSwap(file).run());
		assertTrue(Files.exists(mods.resolve("off.jar")));
	}

	@Test
	void theButtonWorksASecondTime() throws Exception {
		Map<String, String> before = ModFiles.state(mods, waiting);
		ModSwap swap = new ModSwap(write(plan()));
		assertEquals(ModSwap.DONE, swap.run());
		Method button = ModSwap.class.getDeclaredMethod("undoneMessage", boolean.class);
		button.setAccessible(true);
		byte[] moved = Files.readAllBytes(mods.resolve("new.jar"));
		Files.delete(mods.resolve("new.jar"));
		assertTrue(((String) button.invoke(swap, true)).startsWith("Rien n'a changé"));
		Files.write(mods.resolve("new.jar"), moved);
		assertEquals("Tes mods sont comme avant. Relance le jeu quand tu veux.", button.invoke(swap, true));
		assertEquals(before, ModFiles.state(mods, waiting));
		assertFalse(ModJournal.last(work).isOpen());
	}

	private record Step(Path from, Path to, String note, boolean copy) {
		Step(Path plan, String note) {
			this(plan, null, note, false);
		}

		Step inverse() {
			return new Step(to, from, null, false);
		}

		void run() throws IOException {
			if (note != null) Files.writeString(ModSwap.sibling(from, ModSwap.STEPS), note + "\n", java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
			else if (to == null) Files.delete(from);
			else if (copy) Files.copy(from, to);
			else Files.move(from, to);
		}
	}

	private static List<Step> steps(ModPlan plan, Path file) {
		String mark = ".portcraft-" + ModSwap.number(file);
		List<Step> copies = new ArrayList<>();
		List<Step> aside = new ArrayList<>();
		List<Step> placed = new ArrayList<>();
		List<Step> cleaned = new ArrayList<>();
		for (ModPlan.Move move : plan.moves()) {
			Path away = move.from().resolveSibling(move.from().getFileName() + mark);
			boolean copied = !move.from().getParent().equals(move.to().getParent());
			Path ready = copied ? move.to().resolveSibling(move.to().getFileName() + mark + ".part") : away;
			if (copied) copies.add(new Step(move.from(), ready, null, true));
			aside.add(new Step(move.from(), away, null, false));
			placed.add(new Step(ready, move.to(), null, false));
			if (copied) cleaned.add(new Step(away, null, null, false));
		}
		List<Step> all = new ArrayList<>(copies);
		all.add(new Step(file, "ASIDE"));
		all.addAll(aside);
		all.add(new Step(file, "PLACING"));
		all.addAll(placed);
		all.add(new Step(file, "PLACED"));
		all.addAll(cleaned);
		return all;
	}

	/** Écrit le plan sans lancer le programme. */
	private Path write(ModPlan plan) throws IOException {
		Path file = plan.write(work);
		assertNotNull(file);
		return file;
	}

	@Test
	void refusesWhatMovedSinceThePlan() throws Exception {
		Path file = write(plan());
		Files.write(waiting.resolve("new.jar"), ModFiles.fabric("new", "9.9"));
		assertEquals(ModSwap.NOTHING, new ModSwap(file).run());
		assertEquals(Cause.MISSING, ModJournal.last(work).cause(), "fichier téléchargé modifié");

		file = write(plan());
		Files.delete(waiting.resolve("new.jar"));
		assertEquals(ModSwap.NOTHING, new ModSwap(file).run());
		assertEquals(Cause.MISSING, ModJournal.last(work).cause(), "fichier téléchargé supprimé");
		ModFiles.put(waiting, "new.jar", ModFiles.fabric("new", "1.0"));

		file = write(plan());
		byte[] other = ModFiles.fabric("autre", "1.0");
		ModFiles.put(mods, "new.jar", other);
		assertEquals(ModSwap.NOTHING, new ModSwap(file).run());
		assertEquals(Cause.CHANGED, ModJournal.last(work).cause(), "place prise");
		assertArrayEquals(other, Files.readAllBytes(mods.resolve("new.jar")));
		Files.delete(mods.resolve("new.jar"));

		file = write(plan());
		Files.move(mods.resolve("off.jar"), mods.resolve("off.jar.disabled"));
		Map<String, String> before = ModFiles.state(mods, waiting);
		assertEquals(ModSwap.NOTHING, new ModSwap(file).run());
		assertEquals(Cause.CHANGED, ModJournal.last(work).cause(), "mod déjà déplacé");
		assertEquals(before, ModFiles.state(mods, waiting));
	}

	@Test
	void onlyTheLastPlanCounts() throws Exception {
		Path first = write(plan());
		Path second = write(plan());
		assertEquals(ModSwap.NOTHING, new ModSwap(first).run());
		assertEquals("REPLACED", ModSwap.result(first)[1]);
		assertEquals(ModSwap.DONE, new ModSwap(second).run());
		// Relancé par erreur, il ne refait rien.
		assertEquals(ModSwap.DONE, new ModSwap(second).run());
	}

	@Test
	void theWindowCanPutEverythingBack() throws Exception {
		Map<String, String> before = ModFiles.state(mods, waiting);
		ModSwap swap = new ModSwap(write(plan()));
		assertEquals(ModSwap.DONE, swap.run());
		Method button = ModSwap.class.getDeclaredMethod("undoneMessage", boolean.class);
		button.setAccessible(true);
		try (FileChannel game = ModSwap.lock(work, true)) {
			assertNotNull(game);
			assertEquals("Rien n'a changé. Dans le jeu, Portcraft peut aussi remettre tes mods comme avant.", button.invoke(swap, true));
		}
		assertEquals("Tes mods sont comme avant. Relance le jeu quand tu veux.", button.invoke(swap, true));
		assertEquals(before, ModFiles.state(mods, waiting));
		assertEquals(State.UNDONE, ModJournal.last(work).state());
		assertFalse(ModJournal.last(work).isOpen());
	}

	@Test
	void travelsAlone() throws Exception {
		Path jar = AgentJar.installSwap(work);
		try (JarFile content = new JarFile(jar.toFile())) {
			assertEquals(ModSwap.class.getName(), content.getManifest().getMainAttributes().getValue("Main-Class"));
			assertEquals(2, content.size());
		}
		// Une classe interne resterait en dehors de ce fichier, et le programme s'arrêterait au milieu.
		try (var classes = Files.list(Path.of(ModSwap.class.getProtectionDomain().getCodeSource().getLocation().toURI()).resolve("portcraft/agent"))) {
			assertEquals(List.of(), classes.map(file -> file.getFileName().toString()).filter(name -> name.startsWith("ModSwap$")).toList());
		}
		assertEquals(jar, AgentJar.installSwap(work));
	}
}
