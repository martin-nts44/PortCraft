package portcraft.client;

import java.util.List;

import net.minecraft.client.gui.screens.Screen;
import portcraft.roles.Role;
import portcraft.roles.Settings;

/** Les rôles : trois intégrés, et ceux que l'hôte invente. Ils servent à tous ses mondes. */
public final class RolesScreen extends PagedScreen {
	private static final int PER_PAGE = 4;

	public RolesScreen(Screen parent) {
		super(Text.ROLES.get(), parent);
	}

	@Override
	protected void fill() {
		List<Role> roles = Settings.roles();
		for (Role role : pageOf(roles, PER_PAGE)) {
			button(Text.nameOf(role), () -> Screens.open(minecraft, new RoleScreen(this, role)));
		}
		pageButtons(roles, PER_PAGE);
		HostScreen.newcomerButton(this);
		row(button(Text.NEW_ROLE.get(), HALF, () -> Screens.open(minecraft,
				new RoleScreen(this, Settings.create(Text.NEW_ROLE_NAME.get().getString())))), button(Text.BACK.get(), HALF, this::onClose));
	}
}
