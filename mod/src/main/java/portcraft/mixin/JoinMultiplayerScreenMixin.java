package portcraft.mixin;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.MenuButtons;

@Mixin(JoinMultiplayerScreen.class)
abstract class JoinMultiplayerScreenMixin extends Screen {
	private JoinMultiplayerScreenMixin(Component title) {
		super(title);
	}

	/** En haut à gauche : la seule place libre qui ne bouge pas quand la fenêtre change de taille. */
	@Inject(method = "init", at = @At("TAIL"))
	private void portcraft$addJoinButton(CallbackInfo info) {
		addRenderableWidget(MenuButtons.join(this));
	}
}
