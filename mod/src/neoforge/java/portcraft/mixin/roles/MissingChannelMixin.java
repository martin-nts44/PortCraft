package portcraft.mixin.roles;

import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.roles.MissingChannels;

/** Tous les envois à un joueur passent par ici, et c'est la première ligne de cette méthode qui lève l'erreur de NeoForge. */
@Mixin(ServerCommonPacketListenerImpl.class)
abstract class MissingChannelMixin {
	@Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V", at = @At("HEAD"), cancellable = true)
	private void portcraft$dropUnknownChannel(Packet<?> packet, PacketSendListener listener, CallbackInfo info) {
		if ((Object) this instanceof ServerGamePacketListenerImpl connection && MissingChannels.drops(packet, connection)) info.cancel();
	}
}
