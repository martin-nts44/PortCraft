package portcraft.mixin.roles;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.world.FriendLimits;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
	/** Seul un serveur dédié protège les alentours du point d'apparition : en solo, le jeu répond toujours non. */
	@Inject(method = "isUnderSpawnProtection", at = @At("HEAD"), cancellable = true)
	private void portcraft$protectSpawn(ServerLevel level, BlockPos pos, Player player, CallbackInfoReturnable<Boolean> info) {
		if (player instanceof ServerPlayer friend && FriendLimits.protects(level, pos, friend)) info.setReturnValue(true);
	}
}
