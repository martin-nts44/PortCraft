package portcraft.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.JoinScreen;

/**
 * Un serveur peut envoyer un joueur vers un autre serveur sans rien lui demander. Depuis une partie Portcraft,
 * cela ferait sortir l'ami du tunnel et montrerait son adresse IP à ce serveur.
 */
@Mixin(ClientCommonPacketListenerImpl.class)
abstract class TransferMixin {
	@Shadow
	@Final
	protected Connection connection;

	@Inject(method = "handleTransfer", at = @At("HEAD"), cancellable = true)
	private void portcraft$stayInTunnel(ClientboundTransferPacket packet, CallbackInfo info) {
		// Hors du fil principal, le jeu se contente de reprogrammer cet appel : on attend le second.
		if (!Minecraft.getInstance().isSameThread() || !JoinScreen.isPortcraft(connection.getRemoteAddress())) return;
		connection.disconnect(JoinScreen.transferRefused());
		info.cancel();
	}
}
