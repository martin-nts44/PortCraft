package portcraft.mixin;

import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Le jeu part d'un ping de 0 et n'y mélange qu'un quart de chaque mesure, une toutes les 15 secondes : un ami à 100 ms
 * s'afficherait à 25, puis 44, puis 58. La première mesure compte donc en entier.
 */
@Mixin(ServerCommonPacketListenerImpl.class)
abstract class KeepAliveMixin {
	@Shadow
	private int latency;

	/** Le jeu calcule ensuite {@code (latency * 3 + mesure) / 4}. */
	@ModifyVariable(method = "handleKeepAlive", at = @At("STORE"), require = 0)
	private int portcraft$firstMeasure(int measured) {
		return latency == 0 ? measured * 4 : measured;
	}
}
