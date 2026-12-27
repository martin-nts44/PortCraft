package portcraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Changement d'écran, pour Minecraft 26.2 et suivantes. */
final class Screens {
	private Screens() {
	}

	static void open(Minecraft minecraft, Screen screen) {
		minecraft.gui.setScreen(screen);
	}

	/** L'écran affiché, ou {@code null} en jeu. */
	static Screen current(Minecraft minecraft) {
		return minecraft.gui.screen();
	}
}
