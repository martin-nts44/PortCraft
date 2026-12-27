package portcraft.client;

import java.util.List;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Un écran dont la liste peut dépasser la place disponible : elle est alors coupée en pages. */
abstract class PagedScreen extends ColumnScreen {
	private int page;

	PagedScreen(Component title, Screen parent) {
		super(title, parent);
	}

	/** La partie de la liste à montrer sur la page en cours. */
	protected final <T> List<T> pageOf(List<T> all, int perPage) {
		page = Math.max(0, Math.min(page, pages(all, perPage) - 1));
		return all.subList(page * perPage, Math.min(all.size(), (page + 1) * perPage));
	}

	/** Les boutons pour changer de page, seulement s'il y en a plusieurs. */
	protected final void pageButtons(List<?> all, int perPage) {
		int pages = pages(all, perPage);
		if (pages < 2) return;
		Button previous = button(Component.literal("<"), 20, () -> turn(-1));
		Button next = button(Component.literal(">"), 20, () -> turn(1));
		previous.active = page > 0;
		next.active = page < pages - 1;
		Button position = button(Component.literal((page + 1) + " / " + pages), 60, () -> { });
		position.active = false;
		row(previous, position, next);
	}

	protected final void firstPage() {
		page = 0;
	}

	private void turn(int by) {
		page += by;
		rebuildWidgets();
	}

	private static int pages(List<?> all, int perPage) {
		return Math.max(1, (all.size() + perPage - 1) / perPage);
	}
}
