package portcraft.client;

import java.net.URI;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import portcraft.server.Modrinth.Project;

/** Un plugin ou un mod du catalogue : ce qu'il fait, qui l'a écrit, et de quoi l'installer. */
final class ProjectScreen extends ColumnScreen {
	private static final int CELL = 152;

	private final AddonsScreen list;
	private final Project project;
	private boolean running;

	ProjectScreen(Screen parent, AddonsScreen list, Project project) {
		super(Text.literal(AddonText.clean(project.title(), 48)), parent);
		this.list = list;
		this.project = project;
	}

	@Override
	protected void fill() {
		String license = AddonText.license(project);
		text((project.author().isEmpty() ? AddonText.ABOUT_OFFLINE.get(license)
				: AddonText.ABOUT.get(AddonText.clean(project.author(), 32), license, AddonText.count(project.downloads()))).withStyle(ChatFormatting.GRAY));
		text(Text.literal(AddonText.describe(project)));
		// Il a son propre mode d'emploi, et l'une de ses commandes envoie des données ailleurs.
		boolean luckPerms = project.slug().equals("luckperms");
		if (luckPerms) text(AddonText.LUCKPERMS_SENDS.get().withStyle(ChatFormatting.GRAY));
		if (!list.plugins() && !luckPerms) text(AddonText.MODS_NOTE.get().withStyle(ChatFormatting.GRAY));
		text((list.plugins() ? AddonText.TRUST_PLUGIN : AddonText.TRUST_MOD).get().withStyle(ChatFormatting.YELLOW));

		running = list.running();
		boolean here = list.has(project);
		Button install = button((here ? AddonText.UPDATE : AddonText.INSTALL).get(), CELL, () -> {
			if (luckPerms) list.installLuckPerms(this);
			else list.install(this, project);
		});
		install.active = !here || !running;
		install.setTooltip(Tooltip.create((!here ? AddonText.INSTALL_HELP : running ? AddonText.LOCKED : AddonText.UPDATE_HELP).get()));
		Button page = button(AddonText.SEE_PAGE.get(), CELL, () -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(project.page()), true));
		page.setTooltip(Tooltip.create(AddonText.SEE_PAGE_HELP.get()));
		row(install, page);
		button(Text.BACK.get(), this::onClose);
	}

	@Override
	public void tick() {
		if (list.running() != running) rebuildWidgets();
	}
}
