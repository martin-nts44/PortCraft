package portcraft.client;

import java.util.function.IntConsumer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.world.WorldRule;

/** La valeur d'une règle du jeu qui est un nombre. Seul un nombre accepté par le jeu peut être validé. */
final class RuleNumberScreen extends ColumnScreen {
	private static final int MAX_DIGITS = 11;

	private final WorldRule rule;
	private final IntConsumer choice;
	private final int max;
	private String typed;
	private EditBox field;

	RuleNumberScreen(Screen parent, WorldRule rule, IntConsumer choice) {
		super(RuleText.nameOf(rule), parent);
		this.rule = rule;
		this.choice = choice;
		max = RuleText.max(rule);
		typed = Integer.toString(rule.value());
	}

	@Override
	protected void fill() {
		Component about = RuleText.about(rule);
		if (!about.getString().isEmpty()) text(about);
		text((max == Integer.MAX_VALUE ? WorldText.NUMBER_LEAST.get(rule.min()) : WorldText.NUMBER_BETWEEN.get(rule.min(), max)).withStyle(ChatFormatting.GRAY));
		Button apply = button(WorldText.NUMBER_APPLY.get(), HALF, this::apply);
		apply.active = value() != null;
		field = new EnterField(font, HALF, 20, getTitle(), this::apply);
		field.setMaxLength(MAX_DIGITS);
		field.setValue(typed);
		field.setResponder(text -> {
			typed = text;
			apply.active = value() != null;
		});
		row(field, apply);
		button(WorldText.RULE_ORIGINAL.get(rule.initial()), () -> {
			typed = Integer.toString(rule.initial());
			rebuildWidgets();
		});
		button(Text.CANCEL.get(), this::onClose);
	}

	@Override
	protected void setInitialFocus() {
		setInitialFocus(field);
	}

	/** Le nombre tapé, ou {@code null} s'il ne convient pas. */
	private Integer value() {
		try {
			int value = Integer.parseInt(typed.strip());
			return value >= rule.min() && value <= max ? value : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private void apply() {
		Integer value = value();
		if (value == null) return;
		choice.accept(value);
		onClose();
	}
}
