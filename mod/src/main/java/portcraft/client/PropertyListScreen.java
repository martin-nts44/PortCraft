package portcraft.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.server.Property;
import portcraft.server.Property.Type;

/** Des réglages, un par ligne : leur nom, leur valeur, et de quoi revenir en arrière. */
final class PropertyListScreen extends PropertyScreen {
	private static final int LABEL = 164;
	private static final int CONTROL = 116;
	private static final int SMALL = 20;
	private static final int GAP = 4;
	/** Ce qui reste d'un bouton pour son texte. */
	private static final int INSIDE = CONTROL - 8;
	private static final int NOTE = 184;
	private static final int NOTE_BUTTON = 120;
	/** Au-delà, un clic pour passer au suivant serait trop long : une page à part les montre tous. */
	private static final int FEW_CHOICES = 4;
	private static final int LONGEST_NUMBER = 20;
	private static final int GOOD = 0xFFE0E0E0;
	private static final int BAD = 0xFFFF5555;

	private final UnaryOperator<List<Property>> choice;
	/** Les nombres tapés et pas encore enregistrés, par clé. */
	private final Map<String, String> typed = new HashMap<>();
	/** Le nombre refusé dont parle l'écran. */
	private Property wrong;
	private boolean warned;

	/** @param choice les réglages à montrer ici, parmi tous ceux du serveur */
	PropertyListScreen(Screen parent, Component title, PropertyEditor editor, UnaryOperator<List<Property>> choice) {
		super(title, parent, editor);
		this.choice = choice;
	}

	@Override
	protected void content() {
		List<Property> all = choice.apply(editor.properties());
		if (all.isEmpty()) text(PropertyText.NOTHING_FOUND.get().withStyle(ChatFormatting.GRAY));
		int most = AddonsScreen.rows(7, height);
		// Les boutons des pages prennent la place d'une ligne.
		int perPage = all.size() <= most ? most : AddonsScreen.rows(6, height);
		for (Property property : pageOf(all, perPage)) line(property);
		pageButtons(all, perPage);
		note();
		button(Text.BACK.get(), this::onClose);
	}

	// ---- Une ligne ----

	private void line(Property property) {
		if (property.traits().rule() != null) {
			Button open = button(PropertyText.RULE.get(), CONTROL + GAP + SMALL, () -> go(new PropertyRuleScreen(this, editor, property)));
			open.setTooltip(details(property));
			row(name(property, ChatFormatting.WHITE), open);
			return;
		}
		String value = editor.value(property);
		boolean locked = editor.tooLate(property);
		ChatFormatting color = editor.useless(property) ? ChatFormatting.GRAY : editor.worrying(property) ? ChatFormatting.YELLOW : ChatFormatting.WHITE;
		Button reset = resetButton(property, locked);
		if (property.type() == Type.NUMBER) {
			Button less = button(Component.literal("-"), SMALL, () -> step(property, false));
			Button more = button(Component.literal("+"), SMALL, () -> step(property, true));
			row(name(property, color), less, numberField(property, value, less, more), more, reset);
			return;
		}
		Button change = button(shorten(PropertyText.valueOf(property, value)), CONTROL, () -> change(property));
		change.setTooltip(details(property));
		change.active = !locked;
		row(name(property, color), change, reset);
	}

	/** Le nom, et pour un nombre ses bornes en dessous. */
	private Cell name(Property property, ChatFormatting color) {
		MutableComponent text = PropertyText.pick(property.label()).withStyle(color);
		if (property.type() == Type.NUMBER) text = Text.literal("").append(text).append("\n").append(PropertyText.rangeOf(property).withStyle(ChatFormatting.GRAY));
		AbstractWidget name = new MultiLineTextWidget(text, font).setMaxWidth(LABEL).setMaxRows(2);
		name.setTooltip(details(property));
		return new Cell(name, LABEL);
	}

	private Tooltip details(Property property) {
		MutableComponent all = PropertyText.pick(property.help());
		if (property.warning() != null) add(all, PropertyText.pick(property.warning()), ChatFormatting.YELLOW);
		if (property.traits().rule() != null) {
			add(all, PropertyText.RULE_HELP.get(), ChatFormatting.GRAY);
		} else {
			String value = editor.value(property);
			if (value != null && !property.accepts(value)) add(all, PropertyText.REFUSED.get(), ChatFormatting.RED);
			if (property.traits().creation()) add(all, (editor.tooLate(property) ? PropertyText.CREATED : PropertyText.CREATION).get(), ChatFormatting.GRAY);
			if (!property.existsIn(editor.server().gameVersion())) add(all, PropertyText.UNUSED.get(), ChatFormatting.GRAY);
			if (property.type() == Type.NUMBER) add(all, PropertyText.ENTER.get(), ChatFormatting.GRAY);
		}
		add(all, Text.literal(property.key()), ChatFormatting.DARK_GRAY);
		return Tooltip.create(all);
	}

	private static void add(MutableComponent all, MutableComponent more, ChatFormatting color) {
		all.append("\n").append(more.withStyle(color));
	}

	private Component shorten(MutableComponent value) {
		String text = value.getString();
		if (font.width(text) <= INSIDE) return value;
		return Text.literal(font.plainSubstrByWidth(text, INSIDE - font.width("...")) + "...").withStyle(value.getStyle());
	}

	private EditBox numberField(Property property, String value, Button less, Button more) {
		String key = property.key();
		EditBox field = new EnterField(font, CONTROL - 2 * (SMALL + GAP), 20, PropertyText.pick(property.label()), () -> enter(property));
		field.setMaxLength(LONGEST_NUMBER);
		field.setValue(typed.getOrDefault(key, value));
		judge(property, field, less, more);
		field.setTooltip(details(property));
		field.setResponder(now -> {
			if (now.equals(value)) typed.remove(key);
			else typed.put(key, now);
			judge(property, field, less, more);
		});
		return field;
	}

	/** Montre tout de suite si le nombre tapé convient, et si l'on peut encore l'augmenter ou le diminuer. */
	private static void judge(Property property, EditBox field, Button less, Button more) {
		String value = property.fromTyped(field.getValue());
		boolean good = property.accepts(value);
		field.setTextColor(good ? GOOD : BAD);
		less.active = !good || Long.parseLong(value) > property.min();
		more.active = !good || Long.parseLong(value) < property.max();
	}

	private Button resetButton(Property property, boolean locked) {
		String original = editor.original(property);
		boolean already = editor.isOriginal(property);
		Button reset = button(Component.literal("↺"), SMALL, () -> {
			typed.remove(property.key());
			editor.set(property, original);
			refresh();
		});
		reset.active = !already && !locked;
		PropertyText help = already ? PropertyText.ALREADY : original == null ? PropertyText.RESET_REMOVE : property.def() == null ? PropertyText.RESET_FIRST
				: original.equals(property.def()) ? PropertyText.RESET : PropertyText.RESET_SAFE;
		if (locked && !already) help = PropertyText.CREATED;
		reset.setTooltip(Tooltip.create(help.get(PropertyText.valueOf(property, original).getString())));
		return reset;
	}

	// ---- Changer une valeur ----

	private void change(Property property) {
		String value = editor.value(property);
		switch (property.type()) {
			case YES_NO -> toggle(property, value == null || !property.plain(value).equals("true"));
			case CHOICE -> {
				if (property.values().size() > FEW_CHOICES) go(new PropertyChoiceScreen(this, editor, property));
				else set(property, property.values().get((property.values().indexOf(property.plain(value)) + 1) % property.values().size()));
			}
			default -> go(new PropertyValueScreen(this, editor, property));
		}
	}

	private void toggle(Property property, boolean yes) {
		String value = Boolean.toString(yes);
		if (!property.risky(value)) {
			set(property, value);
			return;
		}
		String name = PropertyText.pick(property.label()).getString();
		ServerScreen.ask(this, (yes ? PropertyText.ASK_ON : PropertyText.ASK_OFF).get(name),
				PropertyText.pick(property.help()).append("\n").append(PropertyText.pick(property.warning())),
				(yes ? PropertyText.ON_ANYWAY : PropertyText.OFF_ANYWAY).get(), () -> set(property, value));
	}

	private void set(Property property, String value) {
		editor.set(property, value);
		refresh();
	}

	private void step(Property property, boolean up) {
		String now = property.fromTyped(typed.getOrDefault(property.key(), editor.value(property)));
		typed.remove(property.key());
		set(property, property.accepts(now) ? Long.toString(property.step(Long.parseLong(now), up)) : property.def());
	}

	private void enter(Property property) {
		if (!keep(property)) wrong = property;
		refresh();
	}

	/** Enregistre le nombre tapé. Faux, et rien n'est enregistré, si le serveur le refuserait. */
	private boolean keep(Property property) {
		String text = typed.get(property.key());
		if (text == null) return true;
		String value = property.fromTyped(text);
		if (!property.accepts(value)) return false;
		typed.remove(property.key());
		editor.set(property, value);
		return true;
	}

	// ---- Le bas de l'écran ----

	private void note() {
		String refused = wrong == null ? null : typed.get(wrong.key());
		if (refused != null && !wrong.accepts(wrong.fromTyped(refused))) {
			text(PropertyText.wrong(wrong).withStyle(ChatFormatting.RED));
			return;
		}
		wrong = null;
		if (editor.problem() == null && editor.applicable()) {
			Button apply = button(PropertyText.APPLY.get(), NOTE_BUTTON, () -> {
				editor.apply();
				refresh();
			});
			if (editor.console() == null) {
				apply.active = false;
				apply.setTooltip(Tooltip.create(PropertyText.APPLY_WAIT.get()));
			}
			AbstractWidget offer = new MultiLineTextWidget(PropertyText.APPLY_OFFER.get().withStyle(ChatFormatting.YELLOW), font).setMaxWidth(NOTE).setMaxRows(2);
			row(new Cell(offer, NOTE), apply);
		} else if (editor.problem() == null && editor.applied()) {
			text(PropertyText.APPLIED.get().withStyle(ChatFormatting.GREEN));
		} else {
			remark();
		}
	}

	/** Un nombre refusé n'est jamais enregistré : on le dit une fois, puis on laisse partir. */
	@Override
	public void onClose() {
		if (!warned) {
			for (Property property : editor.properties()) {
				if (keep(property)) continue;
				warned = true;
				wrong = property;
				refresh();
				return;
			}
		}
		super.onClose();
	}

	@Override
	public void removed() {
		editor.properties().forEach(this::keep);
	}
}
