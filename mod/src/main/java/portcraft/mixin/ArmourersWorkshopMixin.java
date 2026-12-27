package portcraft.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.OtherMods;

/**
 * Avec Armourer's Workshop, un joueur peut donner à un mannequin une image prise à l'adresse web de son choix. Le jeu de chaque
 * joueur qui voit ce mannequin irait la chercher lui-même, hors du tunnel, et montrerait son adresse IP à ce site.
 */
@Pseudo
@Mixin(targets = "moe.plushie.armourers_workshop.core.client.texture.PlayerSkinLoader", remap = false)
abstract class ArmourersWorkshopMixin {
	@Inject(method = "resolveSkinWithURL", at = @At("HEAD"), cancellable = true, require = 0)
	private void portcraft$knownSitesOnly(CallbackInfo info, @Local(argsOnly = true) String url) {
		// Le mannequin garde alors son apparence d'origine.
		if (OtherMods.inPortcraftGame() && !OtherMods.isMojangSkin(url)) info.cancel();
	}
}
