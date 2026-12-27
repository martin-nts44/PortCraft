package portcraft.mixin.roles;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.world.FriendLimits;

@Mixin(ChunkMap.class)
abstract class ChunkMapMixin {
	/** Le réglage du jeu vaut pour tout le monde, hôte compris. Ici, seuls les amis reçoivent un monde plus petit. */
	@Inject(method = "getPlayerViewDistance", at = @At("RETURN"), cancellable = true)
	private void portcraft$friendView(ServerPlayer player, CallbackInfoReturnable<Integer> info) {
		int distance = info.getReturnValueI();
		int allowed = FriendLimits.view(player, distance);
		if (allowed != distance) info.setReturnValue(allowed);
	}
}
