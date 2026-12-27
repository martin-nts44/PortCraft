package portcraft.mixin.roles;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Rules;

/** Lance, pour Minecraft 1.21.11 et suivantes : elle repousse et désarçonne même sans blesser. */
@Mixin(LivingEntity.class)
abstract class SpearMixin {
	@Inject(method = "stabAttack", at = @At("HEAD"), cancellable = true)
	private void portcraft$stab(CallbackInfoReturnable<Boolean> info, @Local(argsOnly = true) Entity target) {
		if ((Object) this instanceof ServerPlayer player && !Rules.mayHit(player, target)) info.setReturnValue(false);
	}
}
