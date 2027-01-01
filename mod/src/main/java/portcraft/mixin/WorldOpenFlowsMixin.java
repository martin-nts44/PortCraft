package portcraft.mixin;

import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.MapPlan;

@Mixin(WorldOpenFlows.class)
abstract class WorldOpenFlowsMixin {
	/** Un nouveau monde part vraiment : ses avertissements sont acceptés, son dossier existe. Rouvrir un monde ne passe pas par ici. */
	@Inject(method = "createLevelFromExistingSettings", at = @At("HEAD"))
	private void portcraft$creating(CallbackInfo info) {
		MapPlan.creating();
	}
}
