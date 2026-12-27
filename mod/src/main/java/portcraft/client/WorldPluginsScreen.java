package portcraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;

/** Pourquoi un monde solo n'a pas de plugins, et comment en avoir. En jeu, rien n'est quitté à la place du joueur. */
final class WorldPluginsScreen extends ColumnScreen {
	WorldPluginsScreen(Screen parent) {
		super(WorldText.PLUGINS_TITLE.get(), parent);
	}

	@Override
	protected void fill() {
		text(WorldText.PLUGINS_NOT_HERE.get());
		text(WorldText.PLUGINS_COPY.get());
		if (minecraft.hasSingleplayerServer()) {
			text(WorldText.PLUGINS_PATH.get(Text.HOST_WORLD.get().getString(), SetupText.WITH_PLUGINS.get().getString()).withStyle(ChatFormatting.YELLOW));
		} else {
			button(SetupText.WITH_PLUGINS.get(), () -> go(new NewServerScreen(this, true)));
		}
		text(WorldText.PLUGINS_ROLES.get().withStyle(ChatFormatting.GRAY));
		row(button(Text.ROLES.get(), WorldSettingsScreen.CELL, () -> go(new RolesScreen(this))), button(Text.BACK.get(), WorldSettingsScreen.CELL, this::onClose));
	}
}
