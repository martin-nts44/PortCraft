package portcraft.client;

import java.util.Arrays;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import portcraft.server.Property;
import portcraft.server.RunningServer;

/** Un ancien réglage devenu une règle du jeu : où elle se change maintenant, et deux boutons si le serveur tourne. */
final class PropertyRuleScreen extends PropertyScreen {
	private static final int CELL = 148;

	private final Property property;
	private final String rule;
	/** Le serveur à qui la valeur a été demandée : une seule fois suffit, il annonce ensuite chaque changement. */
	private RunningServer asked;
	private int read = -1;
	/** {@code null} tant que la console ne l'a pas dite. */
	private Boolean now;

	PropertyRuleScreen(Screen parent, PropertyEditor editor, Property property) {
		super(PropertyText.pick(property.label()), parent, editor);
		this.property = property;
		rule = property.traits().rule();
	}

	@Override
	protected Object state() {
		return Arrays.asList(editor.state(), now);
	}

	@Override
	protected void content() {
		boolean ready = editor.console() != null;
		text(PropertyText.pick(property.help()));
		text(PropertyText.RULE_HELP.get().withStyle(ChatFormatting.GRAY));
		text(PropertyText.RULE_COMMAND.get());
		text(Text.literal("/gamerule " + rule + " true").withStyle(ChatFormatting.AQUA));
		if (!ready) text((editor.running() ? PropertyText.APPLY_WAIT : PropertyText.RULE_STOPPED).get().withStyle(ChatFormatting.YELLOW));
		else if (now != null) text(PropertyText.RULE_NOW.get((now ? Text.YES : Text.NO).get().getString()).withStyle(ChatFormatting.GREEN));
		row(button(true, ready), button(false, ready));
		button(Text.BACK.get(), this::onClose);
	}

	private Button button(boolean yes, boolean ready) {
		Button button = button((yes ? PropertyText.TURN_ON : PropertyText.TURN_OFF).get(), CELL, () -> editor.sendRule(rule, yes));
		button.active = ready && (now == null || now != yes);
		if (!ready) button.setTooltip(Tooltip.create((editor.running() ? PropertyText.APPLY_WAIT : PropertyText.RULE_STOPPED).get()));
		return button;
	}

	@Override
	public void tick() {
		listen();
		super.tick();
	}

	private void listen() {
		RunningServer run = editor.console();
		if (run == null) {
			now = null;
			return;
		}
		if (run != asked) {
			asked = run;
			run.send("gamerule " + rule);
		}
		if (read == run.logVersion()) return;
		read = run.logVersion();
		now = Property.ruleIn(run.log(), rule);
	}
}
