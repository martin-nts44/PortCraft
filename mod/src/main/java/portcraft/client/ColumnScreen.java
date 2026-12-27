package portcraft.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Un écran fait de lignes centrées, l'une sous l'autre. Il n'emploie que des widgets et ne dessine rien lui-même :
 * les méthodes de dessin changent souvent d'une version de Minecraft à l'autre.
 */
abstract class ColumnScreen extends Screen {
	/** Largeur d'un bouton seul, et de deux boutons côte à côte avec leur écart. */
	static final int WIDE = 204;
	static final int HALF = 100;

	private static final int MARGIN = 8;
	private static final int ROOMY_GAP = 8;
	private static final int TIGHT_GAP = 3;
	private static final int COLUMN_GAP = 4;
	private static final int BUTTON_HEIGHT = 20;

	protected final Screen parent;
	private final List<List<Cell>> rows = new ArrayList<>();

	/** Un widget et la largeur qui lui est réservée, pour aligner les colonnes d'une ligne à l'autre. */
	protected record Cell(AbstractWidget widget, int width) {
	}

	ColumnScreen(Component title, Screen parent) {
		super(title);
		this.parent = parent;
	}

	/** Ajoute le contenu, de haut en bas. Rappelé à chaque changement d'état. */
	protected abstract void fill();

	@Override
	protected final void init() {
		rows.clear();
		text(getTitle().copy().withStyle(ChatFormatting.BOLD));
		fill();

		int content = 0;
		for (List<Cell> row : rows) content += heightOf(row);
		// Les lignes se resserrent quand l'écran est petit, plutôt que d'en sortir.
		int gaps = Math.max(1, rows.size() - 1);
		int gap = Math.max(TIGHT_GAP, Math.min(ROOMY_GAP, (height - 2 * MARGIN - content) / gaps));
		int y = Math.max(MARGIN, (height - content - gap * (rows.size() - 1)) / 2);
		for (List<Cell> row : rows) {
			int rowHeight = heightOf(row);
			int rowWidth = -COLUMN_GAP;
			for (Cell cell : row) rowWidth += cell.width + COLUMN_GAP;
			int x = (width - rowWidth) / 2;
			for (Cell cell : row) {
				cell.widget.setX(x);
				cell.widget.setY(y + (rowHeight - cell.widget.getHeight()) / 2);
				addRenderableWidget(cell.widget);
				x += cell.width + COLUMN_GAP;
			}
			y += rowHeight + gap;
		}
	}

	private static int heightOf(List<Cell> row) {
		int height = 0;
		for (Cell cell : row) height = Math.max(height, cell.widget.getHeight());
		return height;
	}

	protected final void text(Component text) {
		row(new MultiLineTextWidget(text, font).setMaxWidth(Math.min(320, width - 20)).setCentered(true));
	}

	/** Un texte court calé à gauche dans une colonne de cette largeur. */
	protected final Cell label(Component text, int width) {
		return new Cell(new MultiLineTextWidget(text, font).setMaxWidth(width).setMaxRows(1), width);
	}

	/** Un nom et, dessous, un détail en gris, à côté d'un bouton. Chacun tient sur sa ligne : ce qui dépasse est coupé. */
	protected final Cell label(String name, ChatFormatting color, String detail, int width) {
		Component text = Component.literal(fit(name, width)).withStyle(color).append(Component.literal("\n" + fit(detail, width)).withStyle(ChatFormatting.GRAY));
		return new Cell(new MultiLineTextWidget(text, font).setMaxWidth(width), width);
	}

	/** Une phrase à côté d'un bouton, sur deux lignes au plus. */
	protected final Cell note(Component text, int width) {
		return new Cell(new MultiLineTextWidget(text, font).setMaxWidth(width).setMaxRows(2), width);
	}

	private String fit(String text, int width) {
		return font.width(text) <= width ? text : font.plainSubstrByWidth(text, width - font.width("...")) + "...";
	}

	/** Un bouton seul sur sa ligne. */
	protected final Button button(Component label, Runnable action) {
		Button button = button(label, WIDE, action);
		row(button);
		return button;
	}

	/** Un bouton à placer ensuite dans une ligne. */
	protected final Button button(Component label, int width, Runnable action) {
		return Button.builder(label, pressed -> action.run()).bounds(0, 0, width, BUTTON_HEIGHT).build();
	}

	protected final EditBox field(Component name, int width, int maxLength) {
		EditBox field = new EditBox(font, 0, 0, width, BUTTON_HEIGHT, name);
		field.setMaxLength(maxLength);
		return field;
	}

	protected final void row(AbstractWidget... widgets) {
		List<Cell> row = new ArrayList<>();
		for (AbstractWidget widget : widgets) row.add(new Cell(widget, widget.getWidth()));
		rows.add(row);
	}

	protected final void row(Cell first, AbstractWidget... others) {
		List<Cell> row = new ArrayList<>();
		row.add(first);
		for (AbstractWidget widget : others) row.add(new Cell(widget, widget.getWidth()));
		rows.add(row);
	}

	/** Pour les boutons partagés entre écrans. */
	final void rebuild() {
		rebuildWidgets();
	}

	final void go(Screen next) {
		Screens.open(minecraft, next);
	}

	@Override
	public void onClose() {
		Screens.open(minecraft, parent);
	}
}
