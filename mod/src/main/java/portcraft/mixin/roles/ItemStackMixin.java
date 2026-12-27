package portcraft.mixin.roles;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Rules;

@Mixin(ItemStack.class)
abstract class ItemStackMixin {
	/** Tout ce qui se pose ou transforme un bloc : la réaction du bloc lui-même a déjà eu lieu avant. */
	@Inject(method = "useOn", at = @At("HEAD"), cancellable = true)
	private void portcraft$useOnBlock(UseOnContext context, CallbackInfoReturnable<InteractionResult> info) {
		if (context.getPlayer() instanceof ServerPlayer player && !Rules.mayUseOnBlock(player, (ItemStack) (Object) this)) {
			info.setReturnValue(InteractionResult.FAIL);
		}
	}
}
