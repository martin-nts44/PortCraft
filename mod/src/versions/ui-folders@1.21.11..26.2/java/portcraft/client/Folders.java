package portcraft.client;

import java.nio.file.Path;

import net.minecraft.util.Util;

/** Ouvre un dossier dans l'explorateur de fichiers, pour Minecraft 1.21.11 à 26.2. */
final class Folders {
	private Folders() {
	}

	/** Sur le fil du jeu. Le dossier doit exister. */
	static void open(Path folder) {
		Util.getPlatform().openPath(folder);
	}
}
