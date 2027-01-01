package portcraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import portcraft.roles.Players;

/** La suite de {@link FzzyConfigMixin} : la vérification des droits que celui-ci rétablit commence par redire oui à tous dans un monde solo. */
@Pseudo
@Mixin(targets = "me.fzzyhmstrs.fzzy_config.impl.ConfigApiImpl", remap = false)
abstract class FzzyConfigRightsMixin {
	@ModifyExpressionValue(method = "hasNeededPermLevel(Lnet/minecraft/server/level/ServerPlayer;ILme/fzzyhmstrs/fzzy_config/config/Config;Ljava/util/List;)Z", require = 0,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;isSingleplayer()Z"))
	private boolean portcraft$checkGuests(boolean trusted, @Local(argsOnly = true) ServerPlayer player) {
		return trusted && !Players.isGuest(player.getUUID());
	}
}
