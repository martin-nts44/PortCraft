package portcraft.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import portcraft.agent.ModSwap;
import portcraft.mods.ModChange.Action;
import portcraft.mods.ModJournal.State;
import portcraft.mods.ModPlan.Left;
import portcraft.mods.ModPlan.Why;
import portcraft.server.ServerException;

class ModJournalTest {
	@TempDir
	Path directory;
	private Path mods;
	private Path work;
	private Path waiting;
	private Map<String, String> before;

	@BeforeEach
	void prepare() throws IOException {
		mods = Files.createDirectories(directory.resolve("mods"));
		work = directory.resolve("portcraft/mods-ami");
		waiting = ModPlan.waiting(work);
		ModFiles.put(mods, "off.jar", ModFiles.fabric("off", "1"));
		ModFiles.put(mods, "lib.jar", ModFiles.fabric("lib", "1"));
		ModFiles.put(mods, "asleep.jar.disabled", ModFiles.fabric("asleep", "1"));
		before = ModFiles.state(mods);
	}

	private Path ready(String name, String id, String version) {
		return ModFiles.put(waiting, name, ModFiles.fabric(id, version));
	}

	private void run(ModPlan plan) throws IOException {
		assertEquals(ModSwap.DONE, new ModSwap(plan.write(work)).run());
	}

	private void changeForAlex() throws IOException {
		run(ModPlan.of(List.of(new ModChange(Action.DISABLE, "off", "Off", mods.resolve("off.jar"), null),
				new ModChange(Action.REPLACE, "lib", "Lib", mods.resolve("lib.jar"), ready("lib-2.jar", "lib", "2")),
				new ModChange(Action.ENABLE, "asleep", "Asleep", mods.resolve("asleep.jar.disabled"), null),
				new ModChange(Action.INSTALL, "new", "New", null, ready("new.jar", "new", "1"))), mods, "Alex", "fabric", Map.of()));
	}

	/** Défait tout, et renvoie ce qui est resté tel quel. */
	private List<Left> undo() throws IOException {
		ModPlan plan = ModJournal.last(work).undo(Map.of());
		run(plan);
		ModJournal journal = ModJournal.last(work);
		assertEquals(State.UNDONE, journal.state());
		assertFalse(journal.isOpen());
		assertEquals(plan.left(), journal.left());
		return plan.left();
	}

	@Test
	void knowsWhenNothingWasChanged() {
		ModJournal journal = ModJournal.last(work);
		assertEquals(State.NONE, journal.state());
		assertFalse(journal.isOpen());
		assertFalse(journal.isNew());
		assertEquals(List.of(), journal.moves());
		assertThrows(ServerException.class, () -> journal.undo(Map.of()));
		assertThrows(ServerException.class, () -> journal.retry(Map.of()));
	}

	@Test
	void putsEverythingBack() throws Exception {
		changeForAlex();
		ModJournal journal = ModJournal.last(work);
		assertEquals(List.of("Alex"), journal.friends());
		assertEquals(5, journal.moves().size());
		assertTrue(journal.isNew());
		journal.seen();
		assertFalse(ModJournal.last(work).isNew());
		assertEquals(List.of(), journal.undoneByLauncher());

		assertEquals(List.of(), undo());
		assertEquals(before, ModFiles.state(mods));
		assertEquals(List.of("attente/lib-2.jar", "attente/new.jar"), List.copyOf(ModFiles.state(waiting).keySet()), "gardés pour la prochaine fois");
		assertTrue(ModJournal.last(work).isNew());
	}

	@Test
	void putsBackTheChangesOfSeveralFriendsAtOnce() throws Exception {
		changeForAlex();
		run(ModPlan.of(List.of(new ModChange(Action.REPLACE, "lib", "Lib", mods.resolve("lib-2.jar"), ready("lib-3.jar", "lib", "3")),
				new ModChange(Action.ENABLE, "off", "Off", mods.resolve("off.jar.disabled"), null),
				new ModChange(Action.DISABLE, "new", "New", mods.resolve("new.jar"), null)), mods, "Zoé", "fabric", Map.of()));
		assertEquals(List.of("Alex", "Zoé"), ModJournal.last(work).friends());
		assertEquals(List.of(), undo());
		assertEquals(before, ModFiles.state(mods));
		assertEquals(List.of("attente/lib-2.jar", "attente/lib-3.jar", "attente/new.jar"), List.copyOf(ModFiles.state(waiting).keySet()));
	}

	private void turnOff() throws IOException {
		run(ModPlan.of(List.of(new ModChange(Action.DISABLE, "off", "Off", mods.resolve("off.jar"), null)), mods, "Alex", "fabric", Map.of()));
	}

	@Test
	void undoesAModTurnedOffTwice() throws Exception {
		turnOff();
		Files.move(mods.resolve("off.jar.disabled"), mods.resolve("off.jar"));
		turnOff();
		assertEquals(1, ModJournal.last(work).undo(Map.of()).moves().size());
		assertEquals(List.of(), undo());
		assertEquals(before, ModFiles.state(mods));
	}

	@Test
	void undoesAModThatTheLauncherBroughtBackBesideOurs() throws Exception {
		turnOff();
		ModFiles.put(mods, "off.jar", ModFiles.fabric("off", "1"));
		assertEquals(List.of("Off"), ModJournal.last(work).undoneByLauncher());
		turnOff();
		assertEquals(List.of(), ModJournal.last(work).undoneByLauncher());
		assertEquals(List.of(), undo());
		assertTrue(Files.exists(mods.resolve("off.jar")));
	}

	@Test
	void bringsBackOnlyTheLatestOfTwoVersions() throws Exception {
		turnOff();
		ModFiles.put(mods, "off.jar", ModFiles.fabric("off", "2"));
		turnOff();
		assertEquals(List.of(new Left("Off", Why.TAKEN)), undo());
		assertEquals("2", portcraft.server.ModJar.read(mods.resolve("off.jar"), "fabric").mods().get("off"));
		assertTrue(Files.exists(mods.resolve("off.jar.disabled")));
	}

	@Test
	void undoesAModInstalledTwice() throws Exception {
		for (int i = 0; i < 2; i++) {
			Files.deleteIfExists(mods.resolve("new.jar"));
			run(ModPlan.of(List.of(new ModChange(Action.INSTALL, "new", "New", null, ready("new.jar", "new", "1"))), mods, "Alex", "fabric", Map.of()));
		}
		Files.delete(mods.resolve("new.jar"));
		run(ModPlan.of(List.of(new ModChange(Action.INSTALL, "new", "New", null, ready("nouveau.jar", "new", "1"))), mods, "Alex", "fabric", Map.of()));
		assertEquals(List.of(), undo());
		assertEquals(before, ModFiles.state(mods));
	}

	@Test
	void doesNotRetryWithAnotherFile() throws Exception {
		ModPlan.of(List.of(new ModChange(Action.INSTALL, "new", "New", null, ready("new.jar", "new", "1"))), mods, "Alex").write(work);
		ready("new.jar", "new", "1.0-piege");
		assertEquals(ServerException.Reason.CHECKSUM_MISMATCH, assertThrows(ServerException.class, () -> ModJournal.last(work).retry(Map.of())).reason());
	}

	@Test
	void respectsWhatThePlayerDidSince() throws Exception {
		changeForAlex();
		// Il a remis un mod lui-même, retiré celui de son ami, mis un autre à jour et effacé un des siens.
		Files.move(mods.resolve("off.jar.disabled"), mods.resolve("off.jar"));
		Files.move(mods.resolve("new.jar"), mods.resolve("new.jar.disabled"));
		ModFiles.put(mods, "lib-2.jar", ModFiles.fabric("lib", "2.1"));
		Files.delete(mods.resolve("lib.jar.disabled"));
		ModJournal journal = ModJournal.last(work);
		assertEquals(List.of("Off", "Lib", "New"), journal.undoneByLauncher());
		assertEquals(List.of(new Left("Lib", Why.GONE), new Left("Lib", Why.CHANGED)), undo());
		assertEquals(List.of("mods/asleep.jar.disabled", "mods/lib-2.jar", "mods/off.jar"), List.copyOf(ModFiles.state(mods).keySet()));
		assertTrue(Files.exists(waiting.resolve("new.jar")));
	}

	@Test
	void neverWritesOverAnotherFile() throws Exception {
		changeForAlex();
		byte[] other = ModFiles.fabric("off", "5");
		ModFiles.put(mods, "off.jar", other);
		ModFiles.put(waiting, "new.jar", ModFiles.fabric("new", "7"));
		assertEquals(List.of(new Left("Off", Why.TAKEN)), undo());
		assertEquals(ModFiles.state(mods).get("mods/off.jar"), ModFiles.state(ModFiles.put(directory.resolve("mods2"), "x", other).getParent()).get("mods2/x"));
		assertEquals(List.of("attente/lib-2.jar", "attente/new (2).jar", "attente/new.jar"), List.copyOf(ModFiles.state(waiting).keySet()));
	}

	@Test
	void keepsWhatANewModNeeds() throws Exception {
		changeForAlex();
		ModFiles.put(mods, "fan.jar", ModFiles.fabric("fan", "1", "\"depends\":{\"new\":\"*\",\"lib\":\">=2\"}"));
		List<Left> left = undo();
		assertEquals(2, left.size());
		assertTrue(left.containsAll(List.of(new Left("New", Why.NEEDED), new Left("Lib", Why.NEEDED))), left.toString());
		assertEquals(List.of("mods/asleep.jar.disabled", "mods/fan.jar", "mods/lib-2.jar", "mods/lib.jar.disabled", "mods/new.jar", "mods/off.jar"),
				List.copyOf(ModFiles.state(mods).keySet()));
	}

	@Test
	void doesNotBringBackAModThatNoLongerFits() throws Exception {
		changeForAlex();
		ModFiles.put(mods, "angry.jar", ModFiles.fabric("angry", "1", "\"breaks\":{\"off\":\"*\"}"));
		assertEquals(List.of(new Left("Off", Why.NEEDED)), undo());
		assertTrue(Files.exists(mods.resolve("off.jar.disabled")));
	}

	@Test
	void closesWithoutTheOtherProgramWhenNothingIsLeftToMove() throws Exception {
		changeForAlex();
		for (Path file : ModPlan.files(mods)) Files.delete(file);
		ModPlan plan = ModJournal.last(work).undo(Map.of());
		assertTrue(plan.isEmpty());
		plan.runAfterGame(Path.of("aucun-java"), work);
		assertFalse(ModJournal.last(work).isOpen());
	}

	@Test
	void aMissingProgramLeavesAPlanToRetry() throws Exception {
		ready("new.jar", "new", "1");
		ModPlan plan = ModPlan.of(List.of(new ModChange(Action.INSTALL, "new", "New", null, waiting.resolve("new.jar"))), mods, "Alex");
		assertThrows(ServerException.class, () -> plan.runAfterGame(directory.resolve("pas-de-java"), work));
		ModJournal journal = ModJournal.last(work);
		assertEquals(State.NOT_RUN, journal.state());
		assertFalse(journal.isOpen());
		run(journal.retry(Map.of()));
		assertTrue(ModJournal.last(work).isOpen());
		run(ModJournal.last(work).undo(Map.of()));
		// Les vieux plans ne s'entassent pas.
		run(ModPlan.of(List.of(new ModChange(Action.INSTALL, "new", "New", null, waiting.resolve("new.jar"))), mods, "Alex"));
		try (var files = Files.list(work.resolve("changements"))) {
			assertEquals(List.of("0003.plan", "0004.plan"), files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(".plan")).sorted().toList());
		}
	}

	@Test
	void retriesAnUnfinishedReturn() throws Exception {
		changeForAlex();
		ModJournal.last(work).undo(Map.of()).write(work);
		assertEquals(State.NOT_RUN, ModJournal.last(work).state());
		assertTrue(ModJournal.last(work).isOpen());
		run(ModJournal.last(work).retry(Map.of()));
		assertEquals(before, ModFiles.state(mods));
	}

	@Test
	void retriesAReplacement() throws Exception {
		ModPlan plan = ModPlan.of(List.of(new ModChange(Action.REPLACE, "lib", "Lib", mods.resolve("lib.jar"), ready("lib-2.jar", "lib", "2"))), mods, "Alex");
		plan.write(work);
		assertEquals(plan.moves(), ModJournal.last(work).retry(Map.of()).moves());
	}

	@Test
	void keepsItsHistoryWhenAPlanCannotBeRead() throws Exception {
		changeForAlex();
		Path plan = ModSwap.plan(work, 1);
		byte[] good = Files.readAllBytes(plan);
		Files.writeString(plan, "move\tabîmé\n");
		assertFalse(ModJournal.last(work).isOpen());
		assertEquals(null, ModJournal.last(work).needed(), "aucun ménage dans le doute");
		ModPlan.of(List.of(new ModChange(Action.DISABLE, "new", "New", mods.resolve("new.jar"), null)), mods, "Zoé", "fabric", Map.of()).write(work);
		ModPlan.of(List.of(new ModChange(Action.DISABLE, "new", "New", mods.resolve("new.jar"), null)), mods, "Zoé", "fabric", Map.of()).write(work);
		Files.write(plan, good);
		assertTrue(ModJournal.last(work).isOpen(), "lisible de nouveau : rien n'a été perdu");
	}

	@Test
	void looksAgainAtTheVersionOfTheGame() throws Exception {
		ModFiles.put(mods, "off.jar", ModFiles.fabric("off", "1", "\"depends\":{\"minecraft\":\"1.21.1\"}"));
		turnOff();
		ModPlan.of(List.of(new ModChange(Action.INSTALL, "new", "New", null, ModFiles.put(waiting, "new.jar",
				ModFiles.fabric("new", "1", "\"depends\":{\"minecraft\":\"1.21.1\"}")))), mods, "Alex", "fabric", Map.of("minecraft", "1.21.1")).write(work);
		// Le joueur a mis son jeu à jour entre-temps.
		Map<String, String> updated = Map.of("minecraft", "1.21.4");
		assertEquals(ServerException.Reason.MODS_CLASH, assertThrows(ServerException.class, () -> ModJournal.last(work).retry(updated)).reason());
		ModPlan back = ModJournal.last(work).undo(updated);
		assertEquals(List.of(new Left("Off", Why.NEEDED)), back.left());
		assertEquals(List.of(), back.moves());
		assertEquals(1, ModJournal.last(work).undo(Map.of("minecraft", "1.21.1")).moves().size());
	}

	@Test
	void ignoresADamagedPlan() throws Exception {
		changeForAlex();
		Files.writeString(work.resolve("changements/0002.plan"), "move\tn'importe quoi\n");
		Files.writeString(work.resolve("changements/notes.plan"), "x");
		assertTrue(ModJournal.last(work).isOpen());
		assertEquals(List.of(), undo());
		assertEquals(before, ModFiles.state(mods));
	}
}
