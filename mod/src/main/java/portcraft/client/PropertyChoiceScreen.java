package portcraft.client;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.MutableComponent;
import portcraft.server.Property;

/** Toutes les valeurs possibles d'un réglage, quand il y en a trop pour les faire défiler d'un clic. */
final class PropertyChoiceScreen extends PropertyScreen {
	private static final int CELL = 152;

	private final Property property;

	PropertyChoiceScreen(Screen parent, PropertyEditor editor, Property property) {
		super(PropertyText.pick(property.label()), parent, editor);
		this.property = property;
	}

	@Override
	protected void content() {
		text(PropertyText.pick(property.help()));
		List<String> values = property.values();
		for (int i = 0; i < values.size(); i += 2) {
			if (i + 1 < values.size()) row(choice(values.get(i)), choice(values.get(i + 1)));
			else row(choice(values.get(i)));
		}
		button(Text.CANCEL.get(), this::onClose);
	}

	private Button choice(String value) {
		MutableComponent name = PropertyText.valueOf(property, value);
		if (value.equals(property.plain(editor.value(property)))) name.withStyle(ChatFormatting.AQUA);
		return button(name, CELL, () -> {
			editor.set(property, value);
			onClose();
		});
	}
}
