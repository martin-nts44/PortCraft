package portcraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Touche Tab : le jeu cache la liste à quelqu'un qui est seul dans son monde. Il peut maintenant y voir ses ms. */
@Mixin(PlayerTabOverlay.class)
abstract class TabListMixin {
	@ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isLocalServer()Z"), require = 0)
	private boolean portcraft$evenAlone(boolean alone) {
		return false;
	}
}
