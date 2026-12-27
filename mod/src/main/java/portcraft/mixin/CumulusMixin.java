package portcraft.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.roles.Players;

/** Le menu de l'Aether referme le monde aux autres sur simple message, sans vérifier de qui il vient : seul l'hôte peut le faire. */
@Pseudo
@Mixin(targets = "com.aetherteam.cumulus.network.packets.SetupLevelDisplayPacket", remap = false)
abstract class CumulusMixin {
	@Inject(method = "execute", at = @At("HEAD"), cancellable = true, require = 0)
	private static void portcraft$hostOnly(CallbackInfo info, @Local(argsOnly = true) Player player) {
		if (Players.isGuest(player.getUUID())) info.cancel();
	}
}
