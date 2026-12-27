package portcraft.mixin.roles;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.roles.Rules;

/** Inventaire du nautile, pour Minecraft 1.21.11 et suivantes. */
@Mixin(ServerPlayer.class)
abstract class NautilusMixin {
	@Inject(method = "openNautilusInventory", at = @At("HEAD"), cancellable = true)
	private void portcraft$openNautilus(CallbackInfo info) {
		if (!Rules.mayOpenMount((ServerPlayer) (Object) this)) info.cancel();
	}
}
