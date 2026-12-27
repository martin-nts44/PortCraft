package portcraft.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import portcraft.agent.ModSwap;
import portcraft.mods.ModChange.Action;
import portcraft.server.ModCatalog;

class WaitingFilesTest {
	private static final Instant START = Instant.parse("2026-12-01T12:00:00Z");
	private static final Instant SOON = START.plus(Duration.ofDays(6));
	private static final Instant LATER = START.plus(Duration.ofDays(8));

	@TempDir
	Path directory;
	private Path mods;
	private Path work;
	private Path waiting;

	@BeforeEach
	void prepare() throws IOException {
		mods = Files.createDirectories(directory.resolve("mods"));
		work = directory.resolve("portcraft/mods-ami");
		waiting = Files.createDirectories(ModPlan.waiting(work));
	}

	private Path receive(String name, String id) throws IOException {
		Path file = ModFiles.put(waiting, name, ModFiles.fabric(id, "1"));
		WaitingFiles.note(file, ModCatalog.hash(file), START);
		return file;
	}

	private List<String> left() throws IOException {
		try (Stream<Path> files = Files.list(waiting)) {
			return files.map(file -> file.getFileName().toString()).filter(name -> !name.equals("recus.txt")).sorted().toList();
		}
	}

	private void run(ModPlan plan) throws IOException {
		assertEquals(ModSwap.DONE, new ModSwap(plan.write(work)).run());
	}

	private ModPlan install(Path file, String id) throws IOException {
		return ModPlan.of(List.of(new ModChange(Action.INSTALL, id, id, null, file)), mods, "Alex", "fabric", Map.of());
	}

	@Test
	void erasesOnlyWhatPortcraftPutThere() throws Exception {
		receive("recu.jar", "recu");
		Files.write(receive("modifie.jar", "modifie"), ModFiles.fabric("modifie", "2"));
		Files.move(receive("renomme.jar", "renomme"), waiting.resolve("mon mod.jar"));
		ModFiles.put(waiting, "du-joueur.jar", ModFiles.fabric("joueur", "1"));
		ModFiles.put(waiting, "copie de recu.jar", ModFiles.fabric("recu", "1"));
		ModFiles.put(waiting, "notes.txt", new byte[3]);
		Files.createDirectory(waiting.resolve("dossier.jar"));
		List<String> before = left();
		WaitingFiles.cleanUp(work, SOON);
		assertEquals(before, left(), "encore récent");
		WaitingFiles.cleanUp(work, LATER);
		assertEquals(List.of("copie de recu.jar", "dossier.jar", "du-joueur.jar", "modifie.jar", "mon mod.jar", "notes.txt"), left());
	}

	@Test
	void keepsWhatAChangeStillNeeds() throws Exception {
		run(install(receive("new.jar", "new"), "new"));
		// Le même fichier, repris entre-temps.
		receive("new.jar", "new");
		WaitingFiles.cleanUp(work, LATER);
		assertEquals(List.of("new.jar"), left(), "ce changement peut encore être défait");

		run(ModJournal.last(work).undo(Map.of()));
		ModJournal.last(work).seen();
		assertEquals(List.of("new (2).jar", "new.jar"), left());
		WaitingFiles.cleanUp(work, LATER.plus(Duration.ofDays(6)));
		assertEquals(2, left().size(), "il a servi il y a moins d'une semaine");
		WaitingFiles.cleanUp(work, LATER.plus(Duration.ofDays(8)));
		assertEquals(List.of(), left());
	}

	@Test
	void keepsWhatCanBeRetried() throws Exception {
		install(receive("new.jar", "new"), "new").write(work);
		WaitingFiles.cleanUp(work, LATER);
		assertEquals(List.of("new.jar"), left());
		ModJournal.last(work).seen();
		WaitingFiles.cleanUp(work, LATER.plus(Duration.ofDays(8)));
		assertEquals(List.of(), left());
	}

	@Test
	void doesNothingInDoubt() throws Exception {
		receive("new.jar", "new");
		Files.createDirectories(ModSwap.plan(work, 1).getParent());
		Files.writeString(ModSwap.plan(work, 1), "move\tabîmé\n");
		WaitingFiles.cleanUp(work, LATER);
		assertEquals(List.of("new.jar"), left());
		Files.writeString(waiting.resolve("recus.txt"), "n'importe quoi\n\t\t\t\n../../x\t1\t../../mods/a.jar\t0\n");
		Files.delete(ModSwap.plan(work, 1));
		WaitingFiles.cleanUp(work, LATER);
		assertEquals(List.of("new.jar"), left());
	}

	@Test
	void erasesOldUnfinishedDownloads() throws Exception {
		for (String name : List.of("telechargement-123.part", "portcraft-456.part", "video.part", "telechargement-789.part")) {
			Files.setLastModifiedTime(ModFiles.put(waiting, name, new byte[3]), FileTime.from(name.contains("789") ? SOON : START));
		}
		WaitingFiles.cleanUp(work, LATER);
		assertEquals(List.of("telechargement-789.part", "video.part"), left());
	}

	@Test
	void remembersWhatDownloadsPutThere() throws Exception {
		Path downloads = Files.createDirectories(directory.resolve("Telechargements"));
		DownloadWatch.keep(DownloadWatch.mod(downloads, new SheetMod("new", "New", "1", "", 0, "", List.of(), null, false), "fabric")
				.examine(ModFiles.put(downloads, "new.jar", ModFiles.fabric("new", "1"))), waiting, true);
		assertEquals(List.of("new.jar"), left());
		WaitingFiles.cleanUp(work, Instant.now().plus(Duration.ofDays(8)));
		assertEquals(List.of(), left());
		assertTrue(Files.exists(downloads.resolve("new.jar")), "celui du joueur reste là");
		DownloadWatch.keep(DownloadWatch.any(downloads).examine(downloads.resolve("new.jar")), directory.resolve("serveur"), true);
		assertFalse(Files.exists(directory.resolve("serveur/recus.txt")));
	}
}
