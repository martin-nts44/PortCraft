package portcraft.client;

import java.net.URI;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.network.chat.MutableComponent;
import portcraft.Platform;
import portcraft.server.Hybrids;
import portcraft.server.Hybrids.Page;
import portcraft.server.Hybrids.Trust;
import portcraft.server.Setup.Program;

/** Mods et plugins ensemble : le joueur prend le serveur sur la page de son éditeur, puis montre le fichier. */
final class SetupHybridScreen extends ColumnScreen {
	private static final int ABOUT = 208;
	private static final int BUTTON = 88;

	private final SetupTypeScreen types;

	SetupHybridScreen(SetupTypeScreen types) {
		super(SetupText.KIND_BOTH.get(), types);
		this.types = types;
	}

	@Override
	protected void fill() {
		// Rien n'a été vérifié pour Forge.
		List<Page> pages = Platform.loader().equals("forge") ? List.of() : Hybrids.pages(Platform.gameVersion(), Platform.NEOFORGE);
		if (pages.isEmpty()) {
			text(SetupText.BOTH_NONE.get(Platform.gameVersion()).withStyle(ChatFormatting.YELLOW));
		} else {
			text(SetupText.BOTH_INTRO.get().withStyle(ChatFormatting.YELLOW));
			text(SetupText.BOTH_BY_HAND.get());
			pages.forEach(this::page);
		}
		Button file = button(SetupText.HAVE_FILE.get(), 148, () -> types.pickFile(this));
		file.setTooltip(Tooltip.create(SetupText.HAVE_FILE_HELP.get()));
		row(file, button(Text.BACK.get(), 148, this::onClose));
	}

	private void page(Page page) {
		Program program = page.program();
		MutableComponent about = SetupText.MADE_BY.get(program.name(), program.publisher(), program.license()).append(" ");
		if (page.trust() == Trust.LOW) about.append(SetupText.RISKY.get().withStyle(ChatFormatting.RED)).append(" ");
		about.append(Text.pick(page.note().english(), page.note().french()));
		Button open = button(SetupText.OPEN_PAGE.get(), BUTTON, () -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(program.page())));
		open.setTooltip(Tooltip.create(Text.literal(program.page())));
		row(new Cell(new MultiLineTextWidget(about, font).setMaxWidth(ABOUT), ABOUT), open);
	}
}
