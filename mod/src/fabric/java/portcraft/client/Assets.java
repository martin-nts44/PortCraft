package portcraft.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;

/** Les images du mod, rangées dans son propre jar. */
public final class Assets {
	private static final String ICON = "assets/minecraft/textures/gui/sprites/portcraft/menu.png";

	private Assets() {
	}

	/** {@code null} si elles sont introuvables : le bouton marche alors avec l'image « manquante » du jeu. */
	public static PackResources open() {
		for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
			if (!mod.getMetadata().getId().startsWith("portcraft")) continue;
			for (Path root : mod.getRootPaths()) {
				if (Files.exists(root.resolve(ICON))) {
					return new PathPackResources(new PackLocationInfo("portcraft", Component.literal("Portcraft"),
							PackSource.BUILT_IN, Optional.empty()), root);
				}
			}
		}
		return null;
	}
}
