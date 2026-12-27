package portcraft.mixin;

import java.net.URI;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import portcraft.core.Skins;

/**
 * SkinRestorer cherche les skins chez Mojang. Un lanceur hors ligne détourne ces adresses vers un petit serveur sur ce PC, qui ne connaît
 * que son propre joueur : aucun ami n'aurait de skin.
 */
@Pseudo
@Mixin(targets = "net.lionarius.skinrestorer.skin.provider.builtin.MojangSkinProvider", remap = false)
abstract class SkinRestorerMojangMixin {
	/** Les deux premières méthodes existent jusqu'à Minecraft 26.2, les deux autres ensuite. */
	@ModifyReturnValue(method = {"baseSessionServerUrl", "baseServicesServerUrl", "profileByIdUri", "profileByNameUri"}, at = @At("RETURN"), require = 0)
	private URI portcraft$askMojang(URI address) {
		return Skins.direct(address);
	}
}
