package portcraft.client;

import java.util.function.IntFunction;
import java.util.function.IntConsumer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.world.WorldOptions;

/** Les réglages d'un monde solo qui ne valent que pour les amis. */
final class WorldFriendsScreen extends ColumnScreen {
	private static final int NAME = 178;
	private static final int STEP = 20;
	private static final int VALUE = 76;

	private static final int[] PLAYERS = {2, 3, 4, 5, 6, 7, 8, 10, 12, 16, 20};
	/** Le dernier cran, 0, est celui de l'hôte. */
	private static final int[] VIEW = {3, 4, 5, 6, 8, 10, 12, 16, 0};
	private static final int[] SPAWN = {0, 8, 16, 32, 64, 128};
	private static final int[] IDLE = {0, 5, 10, 15, 30, 60};

	private final WorldOptions options;
	private String welcome;

	WorldFriendsScreen(Screen parent, WorldOptions options) {
		super(WorldText.FRIENDS_TITLE.get(), parent);
		this.options = options;
		welcome = options.values().welcome();
	}

	@Override
	protected void fill() {
		WorldOptions.Values now = options.values();
		text(WorldText.FRIENDS_INTRO.get().withStyle(ChatFormatting.GRAY));
		number(WorldText.MOST_PLAYERS, WorldText.MOST_PLAYERS_HELP, PLAYERS, now.players(), count -> Text.literal(Integer.toString(count)),
				count -> options.change(options.values().withPlayers(count)));
		number(WorldText.VIEW, WorldText.VIEW_HELP, VIEW, now.viewDistance(), chunks -> chunks == 0 ? WorldText.VIEW_SAME.get() : Text.literal(Integer.toString(chunks)),
				chunks -> options.change(options.values().withViewDistance(chunks)));
		number(WorldText.SPAWN, WorldText.SPAWN_HELP, SPAWN, now.spawnProtection(), blocks -> blocks == 0 ? WorldText.NONE.get() : Text.literal(Integer.toString(blocks)),
				blocks -> options.change(options.values().withSpawnProtection(blocks)));
		number(WorldText.IDLE, WorldText.IDLE_HELP, IDLE, now.idleMinutes(), minutes -> minutes == 0 ? WorldText.NEVER.get() : WorldText.MINUTES.get(minutes),
				minutes -> options.change(options.values().withIdleMinutes(minutes)));
		EditBox field = field(WorldText.WELCOME.get(), NAME, WorldOptions.MAX_WELCOME);
		field.setHint(WorldText.WELCOME_HINT.get().withStyle(ChatFormatting.DARK_GRAY));
		field.setValue(welcome);
		field.setResponder(value -> welcome = value);
		row(label(WorldText.WELCOME.get(), 2 * STEP + VALUE + 8), field);
		button(Text.BACK.get(), this::onClose);
	}

	/** Une ligne : le nom, puis la valeur entre deux boutons qui passent au cran d'avant ou d'après. */
	private void number(WorldText name, WorldText help, int[] steps, int value, IntFunction<Component> shown, IntConsumer choice) {
		int at = nearest(steps, value);
		Button less = button(Text.literal("-"), STEP, () -> choose(choice, steps[at - 1]));
		less.active = at > 0;
		Button now = button(shown.apply(value), VALUE, () -> { });
		now.active = false;
		now.setTooltip(Tooltip.create(help.get()));
		Button more = button(Text.literal("+"), STEP, () -> choose(choice, steps[at + 1]));
		more.active = at < steps.length - 1;
		Cell label = label(name.get(), NAME);
		label.widget().setTooltip(Tooltip.create(help.get()));
		row(label, less, now, more);
	}

	private void choose(IntConsumer choice, int value) {
		choice.accept(value);
		rebuildWidgets();
	}

	/** Le cran de cette valeur, ou le plus proche si le fichier a été modifié à la main. */
	private static int nearest(int[] steps, int value) {
		int best = 0;
		for (int i = 0; i < steps.length; i++) {
			if (steps[i] == value) return i;
			if (steps[i] != 0 && Math.abs(steps[i] - value) < Math.abs(steps[best] - value)) best = i;
		}
		return best;
	}

	/** Le message n'est enregistré qu'à la sortie, et non à chaque lettre. */
	@Override
	public void removed() {
		options.change(options.values().withWelcome(welcome));
	}
}
