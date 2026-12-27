package portcraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import portcraft.roles.Settings;

/** Héberger depuis l'écran titre : quelques réglages, puis la liste des mondes du jeu, qui permet aussi d'en créer un. */
public final class HostScreen extends ColumnScreen {
	private boolean blocked;

	public HostScreen(Screen parent) {
		super(Text.HOST_WORLD.get(), parent);
	}

	/** Un seul partage à la fois : pendant celui du serveur, un monde choisi ici ne s'ouvrirait pas. */
	private static boolean serverShared() {
		return Sharing.active() && Sharing.ofServer();
	}

	@Override
	protected void fill() {
		Sharing.forgetNextWorld();
		blocked = serverShared();
		if (blocked) {
			text(Text.SERVER_SHARED.get().withStyle(ChatFormatting.YELLOW));
			button(Text.STOP_SHARING.get(), () -> {
				Sharing.stop();
				rebuildWidgets();
			});
		} else {
			text(Text.HOST_INTRO.get());
			text(Text.INTRO_RELAY.get());
			text(Text.INTRO_DOWNLOAD.get().withStyle(ChatFormatting.GRAY));
			InviteScreen.offlineAccount(this);
			askButton(this);
			newcomerButton(this);
		}
		Button choose = button(Text.CHOOSE_WORLD.get(), () -> {
			Sharing.shareNextWorld();
			Screens.open(minecraft, new SelectWorldScreen(this));
		});
		if (blocked) {
			choose.active = false;
			choose.setTooltip(Tooltip.create(Text.SERVER_SHARED.get()));
		}
		Button plugins = button(SetupText.WITH_PLUGINS.get(), HALF, () -> go(NewServerScreen.forSurvival(this)));
		plugins.setTooltip(Tooltip.create(SetupText.WITH_PLUGINS_HELP.get()));
		Button versions = button(ServerText.OTHERS_SHORT.get(), HALF, () -> go(OtherVersionsScreen.ofSolo(this)));
		versions.setTooltip(Tooltip.create(ServerText.OTHERS_HELP.get()));
		row(plugins, versions);
		button(Text.BACK.get(), this::onClose);
	}

	@Override
	public void tick() {
		if (blocked != serverShared()) rebuildWidgets();
	}

	/** « Demander avant de laisser entrer », oui ou non. */
	static void askButton(ColumnScreen screen) {
		Text answer = Settings.askBeforeEntry() ? Text.YES : Text.NO;
		Button button = screen.button(Text.ASK_FIRST.get(answer.get().getString()), () -> {
			Settings.askBeforeEntry(!Settings.askBeforeEntry());
			screen.rebuild();
		});
		button.setTooltip(Tooltip.create(Text.ASK_FIRST_HELP.get()));
	}

	/** Le rôle donné à quelqu'un qui vient pour la première fois. */
	static void newcomerButton(ColumnScreen screen) {
		Button button = screen.button(Text.NEWCOMERS.get(Text.nameOf(Settings.newcomerRole()).getString()), () -> screen.go(
				new RolePickScreen(screen, Text.NEWCOMERS_TITLE.get(), Settings.newcomerRole().id(), role -> Settings.newcomerRole(role.id()))));
		button.setTooltip(Tooltip.create(Text.NEWCOMERS_HELP.get()));
	}
}
