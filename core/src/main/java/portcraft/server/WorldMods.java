package portcraft.server;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Les mondes solo qu'un mod mis de côté pourrait abîmer : le jeu efface pour de bon les blocs qu'il ne connaît plus. NeoForge et Forge
 * écrivent dans level.dat avec quels mods un monde a été joué ; Fabric n'en dit rien.
 *
 * @param played le nom des mondes joués avec l'un de ces mods
 * @param unsure vrai si d'autres mondes ne disent pas avec quels mods ils ont été joués
 */
public record WorldMods(List<String> played, boolean unsure) {
	/** Lit le disque. */
	public static WorldMods of(Path saves, Set<String> mods) {
		List<String> played = new ArrayList<>();
		boolean unsure = false;
		try (DirectoryStream<Path> worlds = Files.newDirectoryStream(saves, Files::isDirectory)) {
			for (Path world : worlds) {
				if (!Files.isRegularFile(world.resolve("level.dat"))) continue;
				try {
					Map<String, Object> level = Nbt.read(world.resolve("level.dat")).root();
					if (Nbt.map(level, "fml") == null || !(Nbt.map(level, "fml").get("LoadingModList") instanceof Nbt.Listing used)) unsure = true;
					else if (used.values().stream().anyMatch(mod -> mod instanceof Map<?, ?> known && mods.contains(known.get("ModId")))) played.add(name(world, level));
				} catch (IOException e) {
					unsure = true;
				}
			}
		} catch (IOException | DirectoryIteratorException e) {
			// Aucun monde solo, ou dossier illisible : rien à dire.
		}
		played.sort(String.CASE_INSENSITIVE_ORDER);
		return new WorldMods(List.copyOf(played), unsure);
	}

	private static String name(Path world, Map<String, Object> level) {
		String title = Nbt.text(Nbt.map(level, "Data"), "LevelName");
		String name = title == null ? "" : JarInfo.clean(title, JarInfo.MAX_NAME);
		return name.isEmpty() ? world.getFileName().toString() : name;
	}
}
