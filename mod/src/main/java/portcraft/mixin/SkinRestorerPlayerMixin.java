package portcraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.authlib.properties.Property;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import portcraft.core.Skins;

/**
 * SkinRestorer laisse tranquille un joueur qui a déjà un skin. Or celui que donne un lanceur hors ligne n'est visible que sur ce PC : il ne
 * compte pas, et l'hôte reçoit lui aussi un skin que ses amis voient.
 */
@Pseudo
@Mixin(targets = "net.lionarius.skinrestorer.util.PlayerUtils", remap = false)
abstract class SkinRestorerPlayerMixin {
	@ModifyReturnValue(method = "getPlayerSkin", at = @At("RETURN"), require = 0)
	private static Property portcraft$visibleToAll(Property skin) {
		return skin != null && Skins.onlyHere(skin.value()) ? null : skin;
	}
}
