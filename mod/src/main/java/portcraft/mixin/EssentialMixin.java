package portcraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import portcraft.roles.Players;

/**
 * Dans un monde solo ouvert, Minecraft laisse entrer un joueur dont il ne peut pas vérifier le compte. Le mod Essential retire cette
 * tolérance quand le monde n'a pas été ouvert par le bouton « Ouvrir au LAN », et les amis restent dehors. Elle revient ici pour le
 * monde ouvert par Portcraft, où n'arrivent que ses invités ; partout ailleurs, la règle d'Essential reste la même.
 */
@Mixin(targets = "net.minecraft.server.network.ServerLoginPacketListenerImpl$1")
abstract class EssentialMixin {
	@ModifyExpressionValue(method = "run", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;isSingleplayer()Z"))
	private boolean portcraft$keepTolerance(boolean tolerant) {
		return tolerant || Players.onlyGuests();
	}
}
