package portcraft.client;

import java.util.Objects;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Ce que partagent les écrans des réglages d'un serveur : le même fichier, et un affichage qui suit ses changements. */
abstract class PropertyScreen extends PagedScreen {
	protected final PropertyEditor editor;
	private Object shown;
	/** La place du joueur avant de reconstruire l'écran ; -1 : aucune. */
	private int focus = -1;
	private int cursor;

	PropertyScreen(Component title, Screen parent, PropertyEditor editor) {
		super(title, parent);
		this.editor = editor;
	}

	/** Ajoute le contenu, de haut en bas. */
	protected abstract void content();

	/** Change dès que l'écran doit être reconstruit. */
	protected Object state() {
		return editor.state();
	}

	@Override
	protected final void fill() {
		shown = state();
		content();
	}

	/** Un problème de fichier, ou le rappel que le serveur tourne. Faux s'il n'y a rien à dire. */
	protected final boolean remark() {
		if (editor.problem() != null) text(editor.problem().get().withStyle(ChatFormatting.RED));
		else if (editor.running()) text(PropertyText.RUNNING.get().withStyle(ChatFormatting.GRAY));
		else return false;
		return true;
	}

	/** Reconstruit sans que le joueur perde sa place : ni le bouton choisi au clavier, ni le curseur dans un champ. */
	protected final void refresh() {
		focus = children().indexOf(getFocused());
		cursor = getFocused() instanceof EditBox field ? field.getCursorPosition() : 0;
		rebuildWidgets();
	}

	@Override
	protected void setInitialFocus() {
		int place = focus;
		focus = -1;
		if (place < 0 || place >= children().size()) {
			super.setInitialFocus();
			return;
		}
		GuiEventListener widget = children().get(place);
		setInitialFocus(widget);
		if (widget instanceof EditBox field) field.moveCursorTo(cursor, false);
	}

	@Override
	public void tick() {
		editor.tick();
		if (!Objects.equals(shown, state())) refresh();
	}
}
