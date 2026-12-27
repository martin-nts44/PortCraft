package portcraft;

import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;
import net.minecraftforge.fml.loading.moddiscovery.ModInfo;
import net.minecraftforge.forgespi.language.IModInfo;
import net.minecraftforge.forgespi.locating.IModFile;
import portcraft.mods.LoadedMod;

/** Ce que Portcraft demande au chargeur de mods, ici Forge. Sans lien avec Minecraft : utilisable avant son démarrage. */
public final class Platform {
	public static final boolean NEOFORGE = false;

	private Platform() {
	}

	public static Path gameDirectory() {
		return FMLPaths.GAMEDIR.get();
	}

	public static Path configDirectory() {
		return FMLPaths.CONFIGDIR.get();
	}

	/** Là où le joueur range ses mods. */
	public static Path modsDirectory() {
		return FMLPaths.MODSDIR.get();
	}

	public static String gameVersion() {
		return FMLLoader.versionInfo().mcVersion();
	}

	/** En minuscules, comme dans {@link portcraft.core.Situation}. */
	public static String loader() {
		return "forge";
	}

	public static String loaderVersion() {
		return FMLLoader.versionInfo().forgeVersion();
	}

	/** La version de Portcraft, ou une chaîne vide. */
	public static String modVersion() {
		ModFileInfo mod = LoadingModList.get().getModFileById("portcraft");
		return mod == null ? "" : mod.versionString();
	}

	public static boolean isModLoaded(String id) {
		return LoadingModList.get().getModFileById(id) != null;
	}

	/** Le fichier à installer, qui ne sert qu'à Forge. {@code null} s'il est introuvable. */
	public static Path modJar() {
		ModFileInfo mod = LoadingModList.get().getModFileById("portcraft");
		return mod == null ? null : jar(mod.getFile());
	}

	private static Path jar(IModFile file) {
		Path path = file.getFilePath();
		return path.toString().endsWith(".jar") && Files.isRegularFile(path) ? path : null;
	}

	/** Tous les mods chargés, le jeu et le chargeur compris. */
	public static List<LoadedMod> loadedMods() {
		List<LoadedMod> all = new ArrayList<>();
		for (ModInfo mod : LoadingModList.get().getMods()) {
			IModFile file = mod.getOwningFile().getFile();
			boolean game = mod.getModId().equals("minecraft") || mod.getModId().equals("forge");
			IModFile parent = game ? null : container(file);
			Set<String> needs = mod.getDependencies().stream().filter(need -> need.isMandatory() && need.getSide() != IModInfo.DependencySide.SERVER)
					.map(IModInfo.ModVersion::getModId).collect(Collectors.toSet());
			all.add(new LoadedMod(mod.getModId(), mod.getDisplayName(), mod.getVersion().toString(), game ? null : jar(file),
					parent == null ? "" : parent.getModInfos().getFirst().getModId(), Set.of(), needs, false, List.of(file.getSecureJar().getRootPath())));
		}
		return all;
	}

	/** Le fichier de mod qui contient celui-ci, ou {@code null} s'il n'y en a pas. Forge ne le dit pas, mais il le lit à travers l'autre. */
	private static IModFile container(IModFile file) {
		FileSystem inside = file.getFilePath().getFileSystem();
		if (inside == FileSystems.getDefault()) return null;
		try {
			// Par réflexion : Java charge cette classe de Forge de son côté, nommée ici elle ne serait pas la même.
			FileSystem outside = ((Path) inside.getClass().getMethod("getTarget").invoke(inside)).getFileSystem();
			for (ModFileInfo each : LoadingModList.get().getModFiles()) {
				if (each.getFile().getSecureJar().getRootPath().getFileSystem() == outside && !each.getMods().isEmpty()) return each.getFile();
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			// Rangé autrement : on montrera ce mod sans son fichier.
		}
		return null;
	}
}
