package portcraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.Sharing;

/**
 * Le mod e4mc publie sur Internet tout monde qui s'ouvre : une seconde entrée, sans l'accord de l'hôte, par un autre relais.
 * Il se tait quand c'est Portcraft qui ouvre ; le bouton « Ouvrir au LAN » garde son comportement.
 */
@Pseudo
@Mixin(targets = "link.e4mc.QuiclimeSession", remap = false)
abstract class E4mcMixin {
	@Inject(method = "startAsync", at = @At("HEAD"), cancellable = true, require = 0)
	private void portcraft$stayClosed(CallbackInfo info) {
		if (Sharing.opening()) info.cancel();
	}
}
