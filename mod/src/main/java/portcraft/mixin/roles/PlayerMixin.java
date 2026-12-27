package portcraft.mixin.roles;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Rules;

@Mixin(Player.class)
abstract class PlayerMixin {
	@Inject(method = "attack", at = @At("HEAD"), cancellable = true)
	private void portcraft$attack(Entity target, CallbackInfo info) {
		if ((Object) this instanceof ServerPlayer player && !Rules.mayHit(player, target)) info.cancel();
	}

	@Inject(method = "interactOn", at = @At("HEAD"), cancellable = true)
	private void portcraft$touch(CallbackInfoReturnable<InteractionResult> info, @Local(argsOnly = true) Entity target) {
		if ((Object) this instanceof ServerPlayer player && !Rules.mayTouch(player, target)) {
			info.setReturnValue(InteractionResult.FAIL);
		}
	}
}
