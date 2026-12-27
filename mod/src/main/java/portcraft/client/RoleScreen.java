package portcraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import portcraft.roles.Mode;
import portcraft.roles.Permission;
import portcraft.roles.Role;
import portcraft.roles.Settings;

/** Ce qu'un rôle permet. Les rôles intégrés se consultent, les autres se modifient ; chaque clic est enregistré. */
final class RoleScreen extends ColumnScreen {
	private static final int CELL = 154;

	private Role role;
	private String name;
	private boolean deleted;

	RoleScreen(Screen parent, Role role) {
		super(Text.ROLE_TITLE.get(), parent);
		this.role = role;
		this.name = role.name();
	}

	@Override
	protected void fill() {
		boolean fixed = role.builtIn();
		if (fixed) {
			text(Text.nameOf(role).withStyle(ChatFormatting.AQUA));
			text(Text.BUILT_IN.get().withStyle(ChatFormatting.GRAY));
		} else {
			EditBox field = field(Text.ROLE_NAME.get(), 2 * CELL + 4, Role.MAX_NAME);
			field.setValue(name);
			field.setResponder(value -> name = value);
			row(field);
		}
		Button mode = button(Text.GAME_MODE.get(Text.nameOf(role.mode()).getString()), 2 * CELL + 4, this::nextMode);
		mode.setTooltip(Tooltip.create(Text.GAME_MODE_HELP.get()));
		mode.active = !fixed;
		row(mode);
		Permission[] all = Permission.values();
		for (int i = 0; i < all.length; i += 2) {
			if (i + 1 < all.length) row(toggle(all[i]), toggle(all[i + 1]));
			else row(toggle(all[i]));
		}
		if (fixed) {
			button(Text.BACK.get(), this::onClose);
		} else {
			row(button(Text.DELETE_ROLE.get().withStyle(ChatFormatting.RED), CELL, this::delete), button(Text.DONE.get(), CELL, this::onClose));
		}
	}

	private Button toggle(Permission permission) {
		boolean allowed = role.permissions().contains(permission);
		Button button = button(Text.nameOf(permission).get((allowed ? Text.YES : Text.NO).get().getString())
				.withStyle(allowed ? ChatFormatting.WHITE : ChatFormatting.GRAY), CELL, () -> save(role.with(permission, !allowed)));
		button.setTooltip(Tooltip.create(Text.helpFor(permission).get()));
		button.active = !role.builtIn();
		return button;
	}

	private void nextMode() {
		Mode[] all = Mode.values();
		save(role.withMode(all[(role.mode().ordinal() + 1) % all.length]));
	}

	private void save(Role changed) {
		role = changed;
		Settings.save(changed);
		rebuildWidgets();
	}

	private void delete() {
		deleted = true;
		Settings.delete(role.id());
		onClose();
	}

	/** Le nom n'est enregistré qu'à la sortie, et seulement s'il en reste un. */
	@Override
	public void removed() {
		String chosen = name.strip();
		if (deleted || role.builtIn() || chosen.isEmpty() || chosen.equals(role.name())) return;
		role = role.withName(chosen);
		Settings.save(role);
	}
}
