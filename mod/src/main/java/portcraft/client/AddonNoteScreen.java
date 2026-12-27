package portcraft.client;

import java.util.List;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Quelques phrases à lire sur un plugin ou un mod, puis retour. */
final class AddonNoteScreen extends PagedScreen {
	private static final int PER_PAGE = 3;

	private final List<Component> notes;

	AddonNoteScreen(Screen parent, Component title, List<Component> notes) {
		super(title, parent);
		this.notes = notes;
	}

	@Override
	protected void fill() {
		for (Component note : pageOf(notes, PER_PAGE)) text(note);
		pageButtons(notes, PER_PAGE);
		button(Text.DONE.get(), this::onClose);
	}
}
