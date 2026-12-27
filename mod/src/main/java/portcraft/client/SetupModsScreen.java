package portcraft.client;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import portcraft.server.ModCopy.Candidate;

/** Quels mods du joueur vont sur le serveur. Ceux dont on n'est pas sûr viennent en premier. */
final class SetupModsScreen extends PagedScreen {
	private static final int PER_PAGE = 5;

	private final List<Candidate> mods;
	private final Set<Path> copied;
	private final Runnable next;

	/** @param copied les fichiers à copier, modifiés à chaque clic */
	SetupModsScreen(Screen parent, List<Candidate> mods, Set<Path> copied, Runnable next) {
		super(SetupText.MODS_TITLE.get(), parent);
		// Le tri garde l'ordre alphabétique reçu à l'intérieur de chaque groupe.
		this.mods = mods.stream().sorted(Comparator.comparing(Candidate::sure).thenComparing(Candidate::needed, Comparator.reverseOrder())).toList();
		this.copied = copied;
		this.next = next;
	}

	@Override
	protected void fill() {
		text(SetupText.MODS_INTRO.get(copied.size(), mods.size()));
		for (Candidate mod : pageOf(mods, PER_PAGE)) mod(mod);
		pageButtons(mods, PER_PAGE);
		row(button(SetupText.CONTINUE.get(), HALF, next), button(Text.CANCEL.get(), HALF, this::onClose));
	}

	private void mod(Candidate mod) {
		boolean copy = copied.contains(mod.file());
		Button button = button((copy ? SetupText.MOD_COPIED : SetupText.MOD_LEFT).get().withStyle(copy ? ChatFormatting.WHITE : ChatFormatting.GRAY), HALF, () -> {
			if (copy) copied.remove(mod.file());
			else copied.add(mod.file());
			rebuildWidgets();
		});
		button.setTooltip(Tooltip.create((!mod.sure() ? SetupText.MOD_UNSURE : mod.needed() ? SetupText.MOD_NEEDED : SetupText.MOD_CLIENT).get()));
		row(label(Text.literal(Text.safe(mod.name())).withStyle(mod.sure() ? ChatFormatting.WHITE : ChatFormatting.YELLOW), 190), button);
	}
}
