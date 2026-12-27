package portcraft.client;

import java.nio.file.Path;

import com.mojang.blaze3d.Blaze3D;

/** Ouvre un dossier dans l'explorateur de fichiers, pour Minecraft 26.3 et suivantes. */
final class Folders {
	private Folders() {
	}

	/** Sur le fil du jeu. Le dossier doit exister. */
	static void open(Path folder) {
		Blaze3D.openPath(folder);
	}
}
