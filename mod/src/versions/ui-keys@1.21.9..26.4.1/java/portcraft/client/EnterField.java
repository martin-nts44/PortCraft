package portcraft.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** Un champ que la touche Entrée valide, pour Minecraft 1.21.9 et suivantes. */
final class EnterField extends EditBox {
	private final Runnable enter;

	EnterField(Font font, int width, int height, Component name, Runnable enter) {
		super(font, 0, 0, width, height, name);
		this.enter = enter;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!event.isConfirmation()) return super.keyPressed(event);
		enter.run();
		return true;
	}
}
