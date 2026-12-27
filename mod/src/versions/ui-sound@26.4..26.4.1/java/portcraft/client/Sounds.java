package portcraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/** Sons de l'interface, pour Minecraft 26.4 et suivantes. */
final class Sounds {
	private Sounds() {
	}

	/** Quelqu'un demande à entrer. {@code playDelayed} plutôt que {@code play}, dont le type de retour a changé en 1.21.6. */
	static void knock(Minecraft minecraft) {
		minecraft.getSoundManager().playDelayed(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME, 1.0F, 1.0F), 0);
	}
}
