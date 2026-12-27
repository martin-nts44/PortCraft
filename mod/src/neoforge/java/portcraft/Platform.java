package portcraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import net.neoforged.fml.loading.moddiscovery.ModInfo;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.neoforgespi.locating.IModFile;
import portcraft.mods.LoadedMod;

/** Ce que Portcraft demande au chargeur de mods, ici NeoForge. Sans lien avec Minecraft : utilisable avant son démarrage. */
public final class Platform {
	public static final boolean NEOFORGE = true;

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
		return "neoforge";
	}

	public static String loaderVersion() {
		return FMLLoader.versionInfo().neoForgeVersion();
	}

	/** La version de Portcraft, ou une chaîne vide. */
	public static String modVersion() {
		ModFileInfo mod = LoadingModList.get().getModFileById("portcraft");
		return mod == null ? "" : mod.versionString();
	}

	public static boolean isModLoaded(String id) {
		return LoadingModList.get().getModFileById(id) != null;
	}

	/** Le fichier à installer, le même pour tous les chargeurs. {@code null} s'il est introuvable. */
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
			IModFile top = file;
			String inside = "";
			for (IModFile parent = file.getDiscoveryAttributes().parent(); parent != null; parent = parent.getDiscoveryAttributes().parent()) {
				top = parent;
				// Un fichier peut ne contenir que d'autres fichiers, sans être lui-même un mod.
				if (inside.isEmpty() && !parent.getModInfos().isEmpty()) inside = parent.getModInfos().getFirst().getModId();
			}
			boolean game = mod.getModId().equals("minecraft") || mod.getModId().equals("neoforge");
			Set<String> needs = mod.getDependencies().stream()
					.filter(need -> need.getType() == IModInfo.DependencyType.REQUIRED && need.getSide() != IModInfo.DependencySide.SERVER)
					.map(IModInfo.ModVersion::getModId).collect(Collectors.toSet());
			all.add(new LoadedMod(mod.getModId(), mod.getDisplayName(), mod.getVersion().toString(), game || !inside.isEmpty() ? null : jar(top), inside, Set.of(), needs,
					false, List.of(file.getSecureJar().getRootPath())));
		}
		return all;
	}
}
