package portcraft.mixin.roles;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.roles.Rules;

@Mixin(TurtleEggBlock.class)
abstract class TurtleEggBlockMixin {
	@Inject(method = "destroyEgg", at = @At("HEAD"), cancellable = true)
	private void portcraft$trample(Level level, BlockState state, BlockPos pos, Entity entity, int odds, CallbackInfo info) {
		if (!Rules.mayTrample(entity)) info.cancel();
	}
}
