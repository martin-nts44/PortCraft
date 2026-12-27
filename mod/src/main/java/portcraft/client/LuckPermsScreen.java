package portcraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import portcraft.server.HostRights;
import portcraft.server.SavedServer;

/** Le mode d'emploi de LuckPerms, et de quoi donner ses commandes à l'hôte. */
final class LuckPermsScreen extends ColumnScreen {
	private final SavedServer server;
	private boolean asked;
	private boolean ready;

	LuckPermsScreen(Screen parent, SavedServer server) {
		super(AddonText.LUCKPERMS_TITLE.get(), parent);
		this.server = server;
	}

	@Override
	protected void fill() {
		text(AddonText.LUCKPERMS_EDITOR.get());
		text(AddonText.LUCKPERMS_USER.get());
		text(AddonText.LUCKPERMS_SENDS.get().withStyle(ChatFormatting.YELLOW));
		if (asked) text(ServerText.ALL_RIGHTS_DONE.get().withStyle(ChatFormatting.GREEN));
		ready = AddonsScreen.upToDate(server);
		boolean named = HostRights.accepts(minecraft.getUser().getName());
		Button owner = button(ServerText.ALL_RIGHTS.get(), () -> {
			asked = true;
			LocalServers.giveAllRights(minecraft);
			rebuildWidgets();
		});
		owner.active = ready && !asked;
		if (!named) ServerScreen.disable(owner, ServerText.ODD_NAME);
		else owner.setTooltip(Tooltip.create((ready ? AddonText.LUCKPERMS_OWNER_HELP : AddonText.LUCKPERMS_START).get()));
		button(Text.DONE.get(), this::onClose);
	}

	@Override
	public void tick() {
		if (ready != AddonsScreen.upToDate(server)) rebuildWidgets();
	}
}
