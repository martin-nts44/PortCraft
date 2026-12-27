package portcraft.client;

import java.util.List;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Une page courte de l'assistant : quelques phrases, puis des boutons. Échap ramène à l'écran précédent. */
final class SetupNoticeScreen extends ColumnScreen {
	record Action(Component label, Runnable run) {
	}

	private final List<Component> texts;
	private final List<Action> actions;

	SetupNoticeScreen(Screen parent, Component title, List<Component> texts, Action... actions) {
		super(title, parent);
		this.texts = texts;
		this.actions = List.of(actions);
	}

	@Override
	protected void fill() {
		texts.forEach(this::text);
		for (Action action : actions) button(action.label, action.run);
	}
}
