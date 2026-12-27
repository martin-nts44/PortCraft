package portcraft.mixin.roles;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.roles.Rules;

/** Champs piétinés, pour Minecraft 1.21 à 1.21.11. */
@Mixin(FarmBlock.class)
abstract class FarmlandMixin {
	@Inject(method = "turnToDirt", at = @At("HEAD"), cancellable = true)
	private static void portcraft$trample(Entity entity, BlockState state, Level level, BlockPos pos, CallbackInfo info) {
		if (!Rules.mayTrample(entity)) info.cancel();
	}
}
