package portcraft.mixin.roles;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.roles.Rules;

/** Champs piétinés, pour Minecraft 26.3 et suivantes. */
@Mixin(FarmlandBlock.class)
abstract class FarmlandMixin {
	@Inject(method = "turnToBaseBlock", at = @At("HEAD"), cancellable = true)
	private void portcraft$trample(Entity entity, BlockState state, Level level, BlockPos pos, CallbackInfo info) {
		if (!Rules.mayTrample(entity)) info.cancel();
	}
}
