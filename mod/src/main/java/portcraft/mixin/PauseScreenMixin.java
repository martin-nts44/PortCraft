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
	private static final int PORTCRAFT$GAP = 4;

	@Unique
	private Button portcraft$button;
	@Unique
	private Button portcraft$map;

	private PauseScreenMixin(Component title) {
		super(title);
	}

	@Shadow
	public abstract boolean showsPauseMenu();

	@Inject(method = "init", at = @At("TAIL"))
	private void portcraft$addButton(CallbackInfo info) {
		portcraft$button = showsPauseMenu() ? MenuButtons.pause(this) : null;
		portcraft$map = showsPauseMenu() ? MenuButtons.map(this) : null;
		if (portcraft$button == null) return;
		// Les deux côte à côte tiennent dans la plus petite fenêtre du jeu, large de 320.
		int x = (width - portcraft$button.getWidth() - (portcraft$map == null ? 0 : PORTCRAFT$GAP + portcraft$map.getWidth())) / 2;
		portcraft$button.setX(x);
		portcraft$button.setY(height - 28);
		addRenderableWidget(portcraft$button);
		if (portcraft$map == null) return;
		portcraft$map.setX(x + portcraft$button.getWidth() + PORTCRAFT$GAP);
		portcraft$map.setY(height - 28);
		addRenderableWidget(portcraft$map);
	}

	/** Un ami peut demander à entrer pendant que le menu est ouvert, et la carte avancer. */
	@Inject(method = "tick", at = @At("TAIL"))
	private void portcraft$refreshButton(CallbackInfo info) {
		if (portcraft$button == null) return;
		Component label = MenuButtons.pauseLabel();
		if (!label.equals(portcraft$button.getMessage())) portcraft$button.setMessage(label);
		if (portcraft$map == null) return;
		Component map = MenuButtons.mapLabel();
		if (!map.equals(portcraft$map.getMessage())) portcraft$map.setMessage(map);
	}
}
