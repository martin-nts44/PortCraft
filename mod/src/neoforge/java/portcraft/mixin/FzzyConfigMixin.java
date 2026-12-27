package portcraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import portcraft.roles.Players;

/** Fzzy Config laisse n'importe qui changer les réglages de l'hôte dans un monde solo : il n'y attend personne d'autre. */
@Pseudo
@Mixin(targets = "me.fzzyhmstrs.fzzy_config.registry.SyncedConfigRegistry", remap = false)
abstract class FzzyConfigMixin {
	@ModifyExpressionValue(method = "receiveConfigUpdate$fzzy_config", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;isSingleplayer()Z"))
	private boolean portcraft$checkGuests(boolean trusted, @Local(argsOnly = true) ServerPlayer player) {
		return trusted && !Players.isGuest(player.getUUID());
	}
}
