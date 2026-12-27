package portcraft.mixin.roles;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Permission;
import portcraft.roles.Rules;

/** NeoForge laisse certains objets, comme la clé de Create, agir sur un bloc avant le bloc lui-même. */
@Mixin(ItemStack.class)
abstract class ItemFirstUseMixin {
	@Inject(method = "onItemUseFirst", at = @At("HEAD"), cancellable = true)
	private void portcraft$useFirst(UseOnContext context, CallbackInfoReturnable<InteractionResult> info) {
		// Sans message : la suite du clic décide, et prévient s'il le faut.
		if (context.getPlayer() instanceof ServerPlayer player && !Rules.allows(player, Permission.BUILD)) {
			info.setReturnValue(InteractionResult.PASS);
		}
	}
}
