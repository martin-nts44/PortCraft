package portcraft.mixin.roles;

import java.net.SocketAddress;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import portcraft.roles.Players;

/**
 * Le mod Essential met une liste blanche au monde qu'il ouvre et ne la retire pas ensuite. Un monde solo n'a aucun autre moyen
 * d'en avoir une : ceux que l'hôte a acceptés dans Portcraft n'ont pas à y figurer.
 */
@Mixin(PlayerList.class)
abstract class WhitelistMixin {
	@ModifyExpressionValue(method = "canPlayerLogin", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;isWhiteListed(Lcom/mojang/authlib/GameProfile;)Z"))
	private boolean portcraft$invited(boolean listed, @Local(argsOnly = true) SocketAddress address) {
		return listed || Players.invited(address);
	}
}
