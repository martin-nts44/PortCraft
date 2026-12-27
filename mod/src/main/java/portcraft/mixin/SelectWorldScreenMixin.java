package portcraft.mixin;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.MenuButtons;

@Mixin(SelectWorldScreen.class)
abstract class SelectWorldScreenMixin extends Screen {
	private SelectWorldScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void portcraft$remindOfSharing(CallbackInfo info) {
		AbstractWidget hint = MenuButtons.hostHint(this);
		if (hint != null) addRenderableWidget(hint);
	}
}
