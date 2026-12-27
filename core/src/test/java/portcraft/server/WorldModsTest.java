package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorldModsTest {
	private static final byte COMPOUND = 10;

	@TempDir
	Path saves;

	private void world(String folder, Map<String, Object> level) throws IOException {
		Files.write(Files.createDirectories(saves.resolve(folder)).resolve("level.dat"), Nbt.of(level).bytes());
	}

	private static Map<String, Object> playedWith(String... mods) {
		List<Object> list = new ArrayList<>();
		for (String mod : mods) list.add(Map.of("ModId", mod, "ModVersion", "1.0"));
		return Map.of("LoadingModList", new Nbt.Listing(COMPOUND, list));
	}

	@Test
	void findsWorldsPlayedWithAMod() throws IOException {
		world("a", Map.of("Data", Map.of("LevelName", "Zoé et moi"), "fml", playedWith("minecraft", "create")));
		world("b", Map.of("Data", Map.of(), "fml", playedWith("create")));
		world("c", Map.of("Data", Map.of("LevelName", "Sans"), "fml", playedWith("minecraft", "jei")));
		Files.createDirectories(saves.resolve("vide"));
		WorldMods found = WorldMods.of(saves, Set.of("create", "lootr"));
		assertEquals(List.of("b", "Zoé et moi"), found.played());
		assertFalse(found.unsure());
	}

	@Test
	void saysWhenAWorldDoesNotTell() throws IOException {
		world("fabric", Map.of("Data", Map.of("LevelName", "Fabric")));
		assertTrue(WorldMods.of(saves, Set.of("create")).unsure());
		Files.writeString(Files.createDirectories(saves.resolve("abime")).resolve("level.dat"), "abîmé");
		assertTrue(WorldMods.of(saves, Set.of("create")).unsure());
		assertTrue(WorldMods.of(saves, Set.of("create")).played().isEmpty());
	}

	@Test
	void noWorldNoWarning() {
		WorldMods none = WorldMods.of(saves.resolve("absent"), Set.of("create"));
		assertTrue(none.played().isEmpty());
		assertFalse(none.unsure());
	}
}
