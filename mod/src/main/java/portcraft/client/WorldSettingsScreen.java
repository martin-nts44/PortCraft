package portcraft.client;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.WorldData;
import portcraft.roles.Mode;
import portcraft.roles.Players;
import portcraft.world.WorldAccess;
import portcraft.world.WorldOptions;
import portcraft.world.WorldRule;
import portcraft.world.WorldRules;

/** Les réglages du monde solo en cours, ouvert ou non aux amis. Chaque clic s'applique aussitôt. */
public final class WorldSettingsScreen extends ColumnScreen {
	static final int CELL = 154;

	/** {@code null} hors d'une partie solo. */
	private final IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
	private CompletableFuture<List<WorldRule>> pending;
	/** {@code null} tant que le serveur ne les a pas lues. */
	private List<WorldRule> rules;
	private Object shown;

	public WorldSettingsScreen(Screen parent) {
		super(WorldText.SETTINGS.get(), parent);
	}

	/** Le bouton qui y mène, pour les écrans d'une partie solo. */
	static Button button(ColumnScreen screen, int width) {
		Button button = screen.button(WorldText.SETTINGS.get(), width, () -> screen.go(new WorldSettingsScreen(screen)));
		button.setTooltip(Tooltip.create(WorldText.SETTINGS_HELP.get()));
		return button;
	}

	@Override
	protected void fill() {
		if (server == null) {
			text(WorldText.NO_WORLD.get());
			button(WorldText.PLUGINS.get(), () -> go(new WorldPluginsScreen(this)));
			button(Text.BACK.get(), this::onClose);
			return;
		}
		if (rules == null && pending == null) pending = WorldRules.list(server);
		shown = state();
		text(WorldText.INTRO.get().withStyle(ChatFormatting.GRAY));
		row(difficulty(), lock());
		row(mode(), pvp());
		row(rule(RuleText.KEEP_INVENTORY, WorldText.KEEP_ITEMS, WorldText.WAITING), rule(RuleText.COMMAND_BLOCKS, WorldText.COMMAND_BLOCKS, WorldText.COMMAND_BLOCKS_ALWAYS));
		row(rule(RuleText.MONSTERS, WorldText.MONSTERS, WorldText.MONSTERS_ABSENT), rule(RuleText.CREATURES, WorldText.CREATURES, WorldText.WAITING));
		row(button(WorldText.FRIENDS.get(), CELL, () -> go(new WorldFriendsScreen(this, WorldOptions.of(server)))),
				button(WorldText.RULES.get(), CELL, () -> go(new WorldRulesScreen(this, server))));
		row(button(WorldText.PLUGINS.get(), CELL, () -> go(new WorldPluginsScreen(this))), button(Text.BACK.get(), CELL, this::onClose));
	}

	private Button difficulty() {
		WorldData world = server.getWorldData();
		Difficulty[] all = Difficulty.values();
		Difficulty next = all[(world.getDifficulty().ordinal() + 1) % all.length];
		Button button = button(WorldText.DIFFICULTY.get(world.getDifficulty().getDisplayName().getString()), CELL,
				() -> server.execute(() -> server.setDifficulty(next, false)));
		button.active = !world.isHardcore() && !world.isDifficultyLocked();
		button.setTooltip(Tooltip.create((world.isHardcore() ? WorldText.DIFFICULTY_HARDCORE
				: world.isDifficultyLocked() ? WorldText.DIFFICULTY_LOCKED : WorldText.DIFFICULTY_HELP).get()));
		return button;
	}

	private Button lock() {
		WorldData world = server.getWorldData();
		boolean locked = world.isDifficultyLocked();
		Button button = button(WorldText.LOCK.get(RuleText.yesNo(locked)), CELL, () -> server.execute(() -> server.setDifficultyLocked(!locked)));
		button.active = !world.isHardcore();
		button.setTooltip(Tooltip.create((world.isHardcore() ? WorldText.DIFFICULTY_HARDCORE : WorldText.LOCK_HELP).get()));
		return button;
	}

	private Button mode() {
		GameType[] all = GameType.values();
		GameType now = server.getDefaultGameType();
		GameType next = all[(now.ordinal() + 1) % all.length];
		Button button = button(WorldText.MODE.get(Text.nameOf(Mode.valueOf(now.name())).getString()), CELL, () -> server.execute(() -> {
			server.setDefaultGameType(next);
			Players.worldModeChanged();
		}));
		button.setTooltip(Tooltip.create(WorldText.MODE_HELP.get()));
		return button;
	}

	/** Une règle du jeu depuis 1.21.9. Avant, le jeu l'oublie quand le monde se ferme : Portcraft s'en souvient à sa place. */
	private Button pvp() {
		WorldOptions options = WorldOptions.of(server);
		boolean allowed = options.values().pvp();
		Button button = WorldAccess.PVP_IS_A_RULE ? rule(RuleText.PVP, WorldText.PVP, WorldText.WAITING)
				: button(WorldText.PVP.get(RuleText.yesNo(allowed)), CELL, () -> options.change(options.values().withPvp(!allowed)));
		button.setTooltip(Tooltip.create(WorldText.PVP_HELP.get()));
		return button;
	}

	/** Une règle à portée de clic. Celle qui n'existe pas dans cette version est toujours sur oui : le bouton dit pourquoi elle ne se change pas. */
	private Button rule(RuleText wanted, WorldText label, WorldText absent) {
		WorldRule rule = rules == null ? null : wanted.in(rules);
		String answer = rules == null || rules.isEmpty() ? WorldText.WAITING.get().getString() : RuleText.yesNo(rule == null || rule.on());
		Button button = button(label.get(answer), CELL, () -> {
			pending = WorldRules.set(server, rule, rule.on() ? 0 : 1);
		});
		button.active = rule != null;
		button.setTooltip(Tooltip.create(rule == null ? absent.get() : RuleText.helpFor(rule)));
		return button;
	}

	/** Le monde peut aussi changer par une commande, pendant que cet écran est ouvert. */
	private Object state() {
		WorldData world = server.getWorldData();
		return Arrays.asList(world.getDifficulty(), world.isDifficultyLocked(), server.getDefaultGameType(), WorldOptions.of(server).values(), rules);
	}

	@Override
	public void tick() {
		if (server == null) return;
		if (pending != null && pending.isDone()) {
			rules = WorldRules.result(pending);
			pending = null;
		}
		if (!Objects.equals(shown, state())) rebuildWidgets();
	}

	/** L'écran des règles a pu en changer : elles seront relues au retour. */
	@Override
	public void removed() {
		rules = null;
		pending = null;
	}
}
