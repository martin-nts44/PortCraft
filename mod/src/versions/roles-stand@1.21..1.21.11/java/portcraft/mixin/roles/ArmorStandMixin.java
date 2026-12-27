package portcraft.mixin.roles;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Rules;

/** Supports d'armure, pour Minecraft 1.21 à 1.21.11 : ils ont leur propre chemin, à part des autres entités. */
@Mixin(ArmorStand.class)
abstract class ArmorStandMixin {
	@Inject(method = "interactAt", at = @At("HEAD"), cancellable = true)
	private void portcraft$touch(Player user, Vec3 where, InteractionHand hand, CallbackInfoReturnable<InteractionResult> info) {
		if (user instanceof ServerPlayer player && !Rules.mayTouch(player, (ArmorStand) (Object) this)) {
			info.setReturnValue(InteractionResult.FAIL);
		}
	}
}
