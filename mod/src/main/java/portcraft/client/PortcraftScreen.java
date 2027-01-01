package portcraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;

/** Le menu du mod, ouvert depuis l'écran titre : rejoindre un ami, ou héberger un monde. */
public final class PortcraftScreen extends ColumnScreen {
	private String code;
	private boolean codeFound;

	public PortcraftScreen(Screen parent) {
		super(Text.PORTCRAFT.get(), parent);
	}

	@Override
	protected void fill() {
		Sharing.forgetNextWorld();
		if (code == null) {
			code = JoinScreen.codeFromClipboard(minecraft);
			codeFound = !code.isEmpty();
		}
		text(codeFound ? Text.CODE_FOUND.get() : Text.PASTE_CODE.get());
		EditBox field = field(Text.CODE_FIELD.get(), 200, JoinScreen.INVITE_LENGTH);
		field.setHint(Text.CODE_HINT.get());
		field.setValue(code);
		field.setResponder(value -> code = value);
		row(field, button(Text.JOIN.get(), 72, () -> Screens.open(minecraft, new JoinScreen(this, code))));
		text(Text.OR_HOST.get());
		button(Text.HOST_WORLD.get(), () -> Screens.open(minecraft, new HostScreen(this)));
		button(ServerText.MY_SERVERS.get(), () -> Screens.open(minecraft, new ServersScreen(this)))
				.setTooltip(Tooltip.create(ServerText.MY_SERVERS_HELP.get()));
		button(Text.ROLES.get(), () -> Screens.open(minecraft, new RolesScreen(this)));
		Updates.button(this);
		FriendMods.Status unfinished = FriendMods.unfinished();
		if (unfinished != null) button(ModText.UNFINISHED.get().withStyle(ChatFormatting.YELLOW), () -> go(new ModResultScreen(this, unfinished)));
		else if (FriendMods.changed() != null) row(ModResultScreen.undoButton(this));
		if (FriendMods.kept() != null) row(ModResultScreen.rejoinButton(this, this));
		button(Text.BACK.get(), this::onClose);
	}
}
