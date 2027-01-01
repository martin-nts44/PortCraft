package portcraft.mixin;

import net.minecraft.network.Connection;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.client.Pings;

/**
 * Le jeu part d'un ping de 0 et n'y mélange qu'un quart de chaque mesure, une toutes les 15 secondes : un ami à 100 ms
 * s'afficherait à 25, puis 44, puis 58. La première mesure compte donc en entier. Et quand la liaison de Portcraft connaît mieux, c'est elle qui compte.
 */
@Mixin(ServerCommonPacketListenerImpl.class)
abstract class KeepAliveMixin {
	@Shadow
	@Final
	protected Connection connection;

	@Shadow
	private int latency;

	/** Le jeu calcule ensuite {@code (latency * 3 + mesure) / 4}. */
	@ModifyVariable(method = "handleKeepAlive", at = @At("STORE"), require = 0)
	private int portcraft$firstMeasure(int measured) {
		return latency == 0 ? measured * 4 : measured;
	}

	@Inject(method = "latency", at = @At("RETURN"), cancellable = true, require = 0)
	private void portcraft$realTrip(CallbackInfoReturnable<Integer> info) {
		info.setReturnValue(Pings.announced(connection, info.getReturnValueI()));
	}
}
