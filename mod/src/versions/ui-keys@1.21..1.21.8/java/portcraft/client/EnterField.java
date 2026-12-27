package portcraft.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Un champ que la touche Entrée valide, pour Minecraft 1.21.8 et précédentes. */
final class EnterField extends EditBox {
	private final Runnable enter;

	EnterField(Font font, int width, int height, Component name, Runnable enter) {
		super(font, 0, 0, width, height, name);
		this.enter = enter;
	}

	@Override
	public boolean keyPressed(int key, int scan, int modifiers) {
		if (key != GLFW.GLFW_KEY_ENTER && key != GLFW.GLFW_KEY_KP_ENTER) return super.keyPressed(key, scan, modifiers);
		enter.run();
		return true;
	}
}
