package portcraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/** Petite notification en haut à droite, en partie comme dans les menus, pour Minecraft 26.2 et suivantes. */
final class Toasts {
	/** Un identifiant à nous : une nouvelle notification remplace la précédente au lieu de s'empiler. */
	private static final SystemToast.SystemToastId ID = new SystemToast.SystemToastId(8_000L);

	private Toasts() {
	}

	/** Le message doit rester court, 40 caractères environ : il tient sur une seule ligne. */
	static void show(Minecraft minecraft, Component title, Component message) {
		SystemToast.addOrUpdate(minecraft.gui.toastManager(), ID, title, message);
	}
}
