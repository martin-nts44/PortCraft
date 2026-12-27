package portcraft.client;

import java.net.URI;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.Platform;
import portcraft.mods.Finding;
import portcraft.mods.ModChange.Action;
import portcraft.mods.ModPlan;
import portcraft.mods.ModSources.Source;
import portcraft.mods.ModSources.Way;

/** Une différence avec les mods de l'hôte : pourquoi elle compte, d'où vient le mod, et ce que le joueur veut en faire. */
final class FriendModScreen extends ColumnScreen {
	private static final int CELL = 152;

	private final Preparation preparation;
	private final Finding finding;
	/** Vrai depuis le récapitulatif : le choix est fait, il se change dans la liste. */
	private final boolean settled;

	FriendModScreen(Screen parent, Preparation preparation, Finding finding, boolean settled) {
		super(Text.literal(AddonText.clean(preparation.name(finding), 48)), parent);
		this.preparation = preparation;
		this.finding = finding;
		this.settled = settled;
	}

	@Override
	protected void fill() {
		String other = preparation.otherName(finding);
		if (other != null) text(ModText.OTHER_NAME.get(other).withStyle(ChatFormatting.YELLOW));
		text(why());
		Action action = Preparation.possible(finding);
		Source source = preparation.source(finding);
		if (source != null) about(source);
		else if (action == Action.INSTALL || action == Action.REPLACE) text(ModText.SOURCE_LATER.get().withStyle(ChatFormatting.GRAY));

		Button page = source == null || !source.automatic() ? null
				: button(AddonText.SEE_PAGE.get(), CELL, () -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(source.page()), true));
		if (page != null) page.setTooltip(Tooltip.create(AddonText.SEE_PAGE_HELP.get()));
		if (settled || action == null) {
			if (page != null) row(page);
		} else {
			Button choice = button(ModText.THIS_CHOICE.get(FriendModsScreen.nameOf(action).get().getString(),
					(preparation.isChosen(finding) ? Text.YES : Text.NO).get().getString()), CELL, () -> {
						preparation.toggle(finding);
						rebuildWidgets();
					});
			if (page != null) row(choice, page);
			else row(choice);
		}
		button(Text.DONE.get(), this::onClose);
	}

	private Component why() {
		return switch (finding.kind()) {
			case MISSING -> finding.host().version().isEmpty() ? ModText.WHY_MISSING.get()
					: ModText.WHY_MISSING.get().append(" " + ModText.VERSION.get(FriendModsScreen.version(finding.host().version())).getString());
			case DISABLED -> ModText.WHY_DISABLED.get();
			case OTHER_VERSION -> ModPlan.untouchable(finding.id())
					? ModText.WHY_LOADER.get(finding.name(), FriendModsScreen.version(finding.mine().version()), FriendModsScreen.version(finding.host().version()))
					: ModText.WHY_VERSION.get(FriendModsScreen.version(finding.mine().version()), FriendModsScreen.version(finding.host().version()));
			case EXTRA -> (Preparation.possible(finding) == null ? ModText.WHY_INSIDE : ModText.WHY_EXTRA).get();
			case SETTINGS -> ModText.WHY_SETTINGS.get();
			case ADVISED -> ModText.WHY_ADVISED.get();
			case BLOCK_STATES -> ModText.WHY_BLOCKS.get();
		};
	}

	/** Tout ce qui est écrit ici vient de Modrinth, et non de l'hôte. */
	private void about(Source source) {
		if (!source.automatic()) return;
		if (source.project() != null) {
			String license = AddonText.license(source.project());
			text((source.project().author().isEmpty() ? AddonText.ABOUT_OFFLINE.get(license) : AddonText.ABOUT.get(AddonText.clean(source.project().author(), 32), license,
					AddonText.count(source.project().downloads()))).withStyle(ChatFormatting.GRAY));
			text(Text.literal(AddonText.describe(source.project())));
		}
		if (source.littleKnown()) text(ModText.LITTLE_KNOWN.get().withStyle(ChatFormatting.YELLOW));
		if (source.way() == Way.MODRINTH_COPY) text(ModText.SOURCE_COPY.get().withStyle(ChatFormatting.GRAY));
		if (!source.declared()) text(ModText.SOURCE_NOT_DECLARED.get(Platform.gameVersion()).withStyle(ChatFormatting.YELLOW));
	}
}
