package portcraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Changement d'écran, pour Minecraft 1.21 à 26.1.2. */
final class Screens {
	private Screens() {
	}

	static void open(Minecraft minecraft, Screen screen) {
		minecraft.setScreen(screen);
	}

	/** L'écran affiché, ou {@code null} en jeu. */
	static Screen current(Minecraft minecraft) {
		return minecraft.screen;
	}
}
