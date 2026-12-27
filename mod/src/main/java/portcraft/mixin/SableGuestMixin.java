package portcraft.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.JoinScreen;

/** Côté ami, la même chose que {@link SableHostMixin} : ne répond pas à la proposition si elle vient quand même. */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.network.packets.tcp.ClientboundSableUDPActivationPacket", remap = false)
abstract class SableGuestMixin {
	@Inject(method = "handle", at = @At("HEAD"), cancellable = true, require = 0)
	private void portcraft$stayInTunnel(CallbackInfo info) {
		var game = Minecraft.getInstance().getConnection();
		if (game != null && JoinScreen.isPortcraft(game.getConnection().getRemoteAddress())) info.cancel();
	}
}
