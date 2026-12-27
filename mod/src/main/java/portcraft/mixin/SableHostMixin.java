package portcraft.mixin;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.roles.Players;

/**
 * Le mod Sable (physique, Create Aeronautics) propose à chaque joueur une seconde connexion, en UDP, qui ne passerait pas par
 * le tunnel. Sans cette proposition, il envoie les mêmes mouvements par la connexion normale du jeu.
 */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.network.udp.SableUDPServer", remap = false)
abstract class SableHostMixin {
	@Inject(method = "beginAuthentication", at = @At("HEAD"), cancellable = true, require = 0)
	private void portcraft$stayInTunnel(ServerPlayer player, CallbackInfo info) {
		if (Players.isGuest(player.getUUID())) info.cancel();
	}
}
