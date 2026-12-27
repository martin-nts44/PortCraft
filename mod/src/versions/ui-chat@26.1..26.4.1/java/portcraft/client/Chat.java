package portcraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Une ligne dans la discussion de ce joueur seulement, pour Minecraft 26.1 et suivantes. */
final class Chat {
	private Chat() {
	}

	/** Sans effet hors d'une partie. Rien n'est envoyé au serveur. */
	static void show(Minecraft minecraft, Component message) {
		if (minecraft.player != null) minecraft.player.sendSystemMessage(message);
	}
}
