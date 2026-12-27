package portcraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.MutableComponent;
import portcraft.server.Property;

/** Un réglage qui s'écrit : son explication en entier, et un champ aussi large que possible. */
final class PropertyValueScreen extends PropertyScreen {
	private static final int FIELD = 300;
	private static final int CELL = 148;
	private static final int LONGEST = 4096;

	private final Property property;
	private final boolean secret;
	private String typed;
	private boolean wrong;
	private EditBox field;

	PropertyValueScreen(Screen parent, PropertyEditor editor, Property property) {
		super(PropertyText.pick(property.label()), parent, editor);
		this.property = property;
		secret = property.traits().secret();
		String value = editor.value(property);
		typed = secret || value == null ? "" : property.toTyped(value);
	}

	@Override
	protected void content() {
		text(PropertyText.pick(property.help()));
		if (property.warning() != null) text(PropertyText.pick(property.warning()).withStyle(ChatFormatting.YELLOW));
		if (property.traits().creation()) text(PropertyText.CREATION.get().withStyle(ChatFormatting.GRAY));

		Button save = button(PropertyText.SAVE.get(), CELL, this::save);
		save.active = usable();
		field = new EnterField(font, FIELD, 20, getTitle(), this::save);
		// Une valeur déjà plus longue ne doit pas être coupée.
		field.setMaxLength(Math.max(LONGEST, typed.length()));
		if (secret) field.setHint(PropertyText.NEW_SECRET.get().withStyle(ChatFormatting.DARK_GRAY));
		field.setValue(typed);
		field.setResponder(value -> {
			typed = value;
			save.active = usable();
		});
		row(field);
		if (wrong) text(PropertyText.wrong(property).withStyle(ChatFormatting.RED));
		text(about().withStyle(ChatFormatting.DARK_GRAY));
		row(save, button(Text.CANCEL.get(), CELL, this::onClose));
	}

	/** La clé du fichier, avec la valeur d'origine ; celle d'un secret n'apprendrait rien. */
	private MutableComponent about() {
		MutableComponent key = Text.literal(property.key() + " - ");
		if (secret) return key.append(PropertyText.SECRET_HIDDEN.get());
		if (property.def() == null) return Text.literal(property.key());
		return key.append(PropertyText.ORIGINAL.get(PropertyText.valueOf(property, property.def()).getString()));
	}

	/** Enregistrer un champ laissé vide effacerait le mot de passe sans le dire. */
	private boolean usable() {
		return !secret || !typed.isBlank();
	}

	private void save() {
		if (!usable()) return;
		String value = property.fromTyped(typed);
		wrong = !property.accepts(value);
		if (wrong) {
			refresh();
			return;
		}
		editor.set(property, value);
		onClose();
	}

	/** Le curseur est tout de suite dans le champ. */
	@Override
	protected void setInitialFocus() {
		super.setInitialFocus();
		if (getFocused() == null) setInitialFocus(field);
	}
}
