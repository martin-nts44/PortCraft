package portcraft.mixin.roles;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Rules;

/** Dégâts, pour Minecraft 1.21 et 1.21.1. */
@Mixin(Entity.class)
abstract class EntityMixin {
	/** Toute blessure passe par cette question, quelle que soit l'arme et la cible. */
	@Inject(method = "isInvulnerableTo", at = @At("HEAD"), cancellable = true)
	private void portcraft$shield(DamageSource source, CallbackInfoReturnable<Boolean> info) {
		if (Rules.shields((Entity) (Object) this, source)) info.setReturnValue(true);
	}
}
