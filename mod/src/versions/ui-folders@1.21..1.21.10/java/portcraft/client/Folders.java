package portcraft.client;

import java.nio.file.Path;

import net.minecraft.Util;

/** Ouvre un dossier dans l'explorateur de fichiers, pour Minecraft 1.21.10 et précédentes. */
final class Folders {
	private Folders() {
	}

	/** Sur le fil du jeu. Le dossier doit exister. */
	static void open(Path folder) {
		Util.getPlatform().openPath(folder);
	}
}
