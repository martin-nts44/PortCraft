package portcraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.ModOrigin;
import portcraft.mods.LoadedMod;

/** Ce que Portcraft demande au chargeur de mods, ici Fabric. Sans lien avec Minecraft : utilisable avant son démarrage. */
public final class Platform {
	public static final boolean NEOFORGE = false;

	private Platform() {
	}

	public static Path gameDirectory() {
		return FabricLoader.getInstance().getGameDir();
	}

	public static Path configDirectory() {
		return FabricLoader.getInstance().getConfigDir();
	}

	/** Là où le joueur range ses mods. */
	public static Path modsDirectory() {
		// Certains lanceurs le déplacent.
		String chosen = System.getProperty("fabric.modsFolder");
		return chosen == null ? gameDirectory().resolve("mods") : Path.of(chosen);
	}

	public static String gameVersion() {
		return versionOf("minecraft");
	}

	/** En minuscules, comme dans {@link portcraft.core.Situation}. */
	public static String loader() {
		return "fabric";
	}

	public static String loaderVersion() {
		return versionOf("fabricloader");
	}

	/** La version de Portcraft, ou une chaîne vide. */
	public static String modVersion() {
		return isModLoaded("portcraft") ? versionOf("portcraft") : "";
	}

	private static String versionOf(String id) {
		return FabricLoader.getInstance().getModContainer(id).orElseThrow().getMetadata().getVersion().getFriendlyString();
	}

	public static boolean isModLoaded(String id) {
		return FabricLoader.getInstance().isModLoaded(id);
	}

	/** Le fichier à installer, le même pour tous les chargeurs. {@code null} s'il est introuvable. */
	public static Path modJar() {
		return FabricLoader.getInstance().getModContainer("portcraft").map(Platform::jar).orElse(null);
	}

	/** Le fichier de ce mod, ou {@code null} s'il est livré dans un autre. */
	private static Path jar(ModContainer mod) {
		if (mod.getOrigin().getKind() != ModOrigin.Kind.PATH) return null;
		return mod.getOrigin().getPaths().stream().filter(path -> path.toString().endsWith(".jar") && Files.isRegularFile(path)).findFirst().orElse(null);
	}

	/** Tous les mods chargés, le jeu et le chargeur compris. */
	public static List<LoadedMod> loadedMods() {
		List<LoadedMod> all = new ArrayList<>();
		for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
			ModMetadata about = mod.getMetadata();
			Set<String> needs = about.getDependencies().stream().filter(need -> need.getKind() == ModDependency.Kind.DEPENDS).map(ModDependency::getModId)
					.collect(Collectors.toSet());
			all.add(new LoadedMod(about.getId(), about.getName(), about.getVersion().getFriendlyString(), about.getType().equals("builtin") ? null : jar(mod),
					mod.getContainingMod().map(parent -> parent.getMetadata().getId()).orElse(""), Set.copyOf(about.getProvides()), needs,
					about.getEnvironment() == ModEnvironment.CLIENT, mod.getRootPaths()));
		}
		return all;
	}
}
