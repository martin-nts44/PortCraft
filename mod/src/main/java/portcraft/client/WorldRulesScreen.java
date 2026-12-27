package portcraft.client;

import java.text.Collator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.MutableComponent;
import portcraft.world.WorldRule;
import portcraft.world.WorldRules;

/** Toutes les règles du jeu de cette version : les plus utiles d'abord, puis par groupe, avec une recherche. */
final class WorldRulesScreen extends PagedScreen {
	private static final int PER_PAGE = 6;
	private static final int LINE = 2 * WorldSettingsScreen.CELL + 4;

	private final IntegratedServer server;
	private CompletableFuture<List<WorldRule>> pending;
	/** {@code null} tant que le serveur ne les a pas lues. */
	private List<WorldRule> rules;
	private EditBox field;
	private String search = "";
	/** 0 pour les règles les plus utiles, puis un par groupe de Minecraft, et le dernier pour toutes. */
	private int group;

	WorldRulesScreen(Screen parent, IntegratedServer server) {
		super(WorldText.RULES_TITLE.get(), parent);
		this.server = server;
	}

	@Override
	protected void fill() {
		if (rules == null && pending == null) pending = WorldRules.list(server);
		List<String> groups = groups();
		// Il en reste moins si une lecture échoue.
		group = Math.min(group, groups.size() - 1);
		Button choice = button(WorldText.RULES_SHOWN.get(groups.get(group)), WorldSettingsScreen.CELL, () -> {
			group = (group + 1) % groups.size();
			firstPage();
			rebuildWidgets();
		});
		// Une recherche porte sur toutes les règles.
		choice.active = rules != null && search.isBlank();
		field = field(WorldText.RULES_SEARCH.get(), WorldSettingsScreen.CELL, 40);
		field.setHint(WorldText.RULES_SEARCH.get().withStyle(ChatFormatting.DARK_GRAY));
		field.setValue(search);
		field.setResponder(this::search);
		row(choice, field);
		if (rules == null) {
			text(WorldText.RULES_READING.get());
		} else {
			List<WorldRule> found = found(groups.get(group));
			if (found.isEmpty()) text(WorldText.RULES_NONE.get());
			for (WorldRule rule : pageOf(found, PER_PAGE)) row(line(rule));
			pageButtons(found, PER_PAGE);
		}
		button(Text.BACK.get(), this::onClose);
	}

	private Button line(WorldRule rule) {
		MutableComponent label = WorldText.RULE_LINE.get(RuleText.nameOf(rule).getString(), RuleText.answer(rule, rule.value()));
		Button button = button(label.withStyle(rule.value() == rule.initial() ? ChatFormatting.WHITE : ChatFormatting.YELLOW), LINE, () -> {
			if (rule.yesNo()) change(rule, rule.on() ? 0 : 1);
			else go(new RuleNumberScreen(this, rule, value -> change(rule, value)));
		});
		button.setTooltip(Tooltip.create(RuleText.helpFor(rule)));
		return button;
	}

	private void change(WorldRule rule, int value) {
		pending = WorldRules.set(server, rule, value);
	}

	private void search(String text) {
		if (text.equals(search)) return;
		search = text;
		firstPage();
		rebuildWhileTyping();
	}

	/** Le champ est recréé avec le reste : il reprend le clavier, et le curseur sa place au milieu du mot. */
	private void rebuildWhileTyping() {
		int cursor = field.getCursorPosition();
		rebuildWidgets();
		setInitialFocus(field);
		field.moveCursorTo(cursor, false);
	}

	private List<String> groups() {
		List<String> groups = new ArrayList<>();
		groups.add(WorldText.RULES_USEFUL.get().getString());
		if (rules != null) rules.stream().map(rule -> rule.group().getString()).distinct().sorted(Collator.getInstance()).forEach(groups::add);
		groups.add(WorldText.RULES_ALL.get().getString());
		return groups;
	}

	private List<WorldRule> found(String chosen) {
		if (search.isBlank() && group == 0) return Stream.of(RuleText.values()).map(text -> text.in(rules)).filter(Objects::nonNull).toList();
		String wanted = plain(search);
		boolean all = !search.isBlank() || group == groups().size() - 1;
		return rules.stream().filter(rule -> all || rule.group().getString().equals(chosen))
				.filter(rule -> plain(RuleText.nameOf(rule).getString()).contains(wanted) || plain(rule.name()).contains(wanted))
				.sorted(Comparator.comparing(rule -> RuleText.nameOf(rule).getString(), Collator.getInstance())).toList();
	}

	/** Sans accents ni majuscules : « regeneration » trouve « Régénération ». */
	private static String plain(String text) {
		return Normalizer.normalize(text.strip(), Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
	}

	@Override
	public void tick() {
		if (pending == null || !pending.isDone()) return;
		rules = WorldRules.result(pending);
		pending = null;
		if (field.isFocused()) rebuildWhileTyping();
		else rebuildWidgets();
	}
}
