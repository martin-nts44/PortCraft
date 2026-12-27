package portcraft.client;

import java.util.List;
import java.util.function.Consumer;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.roles.Role;
import portcraft.roles.Settings;

/** Choisir un rôle dans la liste. Un clic suffit, et aucun rôle n'est donné au passage, contrairement à un bouton qui défile. */
final class RolePickScreen extends PagedScreen {
	private static final int PER_PAGE = 6;

	private final String current;
	private final Consumer<Role> choice;

	RolePickScreen(Screen parent, Component title, String current, Consumer<Role> choice) {
		super(title, parent);
		this.current = current;
		this.choice = choice;
	}

	@Override
	protected void fill() {
		List<Role> roles = Settings.roles();
		for (Role role : pageOf(roles, PER_PAGE)) {
			boolean chosen = role.id().equals(current);
			Component name = Text.nameOf(role);
			Button button = button(chosen ? Text.CURRENT.get(name.getString()) : name, () -> {
				choice.accept(role);
				onClose();
			});
			button.active = !chosen;
		}
		pageButtons(roles, PER_PAGE);
		button(Text.CANCEL.get(), this::onClose);
	}
}
