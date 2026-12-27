package portcraft.mixin.roles;

import net.minecraft.network.protocol.game.ServerboundChatSessionUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.roles.Players;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ChatKeyMixin {
	@Shadow
	public ServerPlayer player;

	/** Voir {@link Players#cannotSign}. */
	@Inject(method = "handleChatSessionUpdate", at = @At("HEAD"), cancellable = true)
	private void portcraft$unsigned(ServerboundChatSessionUpdatePacket packet, CallbackInfo info) {
		if (Players.cannotSign(player.getUUID())) info.cancel();
	}
}
