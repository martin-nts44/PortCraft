package portcraft.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.PingLabel;
import portcraft.client.Pings;

/** Touche Tab : le ping de chaque joueur en millisecondes. Un autre mod qui change cette liste ne doit pas empêcher le jeu de démarrer. */
@Mixin(PlayerTabOverlay.class)
abstract class PlayerTabOverlayMixin {
	@ModifyConstant(method = "render", constant = @Constant(intValue = 13), require = 0)
	private int portcraft$roomForPing(int kept) {
		return PingLabel.room(kept, Minecraft.getInstance().font);
	}

	@Inject(method = "renderPingIcon", at = @At("HEAD"), cancellable = true, require = 0)
	private void portcraft$pingInNumbers(GuiGraphics graphics, int width, int x, int y, PlayerInfo player, CallbackInfo info) {
		Font font = Minecraft.getInstance().font;
		int latency = Pings.shown(player);
		String text = PingLabel.text(latency);
		graphics.drawString(font, text, x + width - 1 - font.width(text), y, PingLabel.color(latency));
		info.cancel();
	}
}
