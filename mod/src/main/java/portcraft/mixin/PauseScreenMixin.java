package portcraft.mixin;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.MenuButtons;

@Mixin(PauseScreen.class)
abstract class PauseScreenMixin extends Screen {
	@Unique
	private Button portcraft$button;

	private PauseScreenMixin(Component title) {
		super(title);
	}

	@Shadow
	public abstract boolean showsPauseMenu();

	@Inject(method = "init", at = @At("TAIL"))
	private void portcraft$addButton(CallbackInfo info) {
		portcraft$button = showsPauseMenu() ? MenuButtons.pause(this) : null;
		if (portcraft$button == null) return;
		portcraft$button.setX((width - portcraft$button.getWidth()) / 2);
		portcraft$button.setY(height - 28);
		addRenderableWidget(portcraft$button);
	}

	/** Un ami peut demander à entrer pendant que le menu est ouvert. */
	@Inject(method = "tick", at = @At("TAIL"))
	private void portcraft$refreshButton(CallbackInfo info) {
		if (portcraft$button == null) return;
		Component label = MenuButtons.pauseLabel();
		if (!label.equals(portcraft$button.getMessage())) portcraft$button.setMessage(label);
	}
}
