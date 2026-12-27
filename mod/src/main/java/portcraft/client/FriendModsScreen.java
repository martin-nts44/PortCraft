package portcraft.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.core.Invite;
import portcraft.mods.Finding;
import portcraft.mods.Finding.Kind;
import portcraft.mods.ModChange.Action;
import portcraft.mods.ModSheet;

/** Ce qui diffère entre les mods de ce joueur et ceux de l'hôte, et ce qu'il accepte de changer, mod par mod. */
final class FriendModsScreen extends PagedScreen {
	private static final int CELL = 152;
	private static final int NAME = 176;
	private static final int CHOICE = 106;
	private static final int DETAILS = 20;
	/** Les plus petites listes, avec et sans la ligne des mods conseillés. */
	private static final int LEAST = 3;
	/** Au-delà, une installation à part donne moins de travail au joueur. */
	private static final int MANY = 10;

	private final List<Finding> findings;
	private final Consumer<Boolean> answer;
	private Preparation preparation;
	private boolean advised;
	/** Vrai une fois l'hôte prévenu : il n'attend plus, et l'on ne peut plus entrer sans repasser par l'invitation. */
	private boolean answered;

	/** @param answer vrai pour entrer tout de suite, faux pour y renoncer : l'hôte n'attend alors plus. Peut être appelé plusieurs fois */
	FriendModsScreen(Screen parent, ModSheet host, List<Finding> findings, Consumer<Boolean> answer) {
		super(ModText.TITLE.get(), parent);
		this.findings = findings;
		this.answer = answer;
		preparation = new Preparation(host, findings, null);
	}

	/** Retient cette invitation, pour revenir chez l'hôte après avoir relancé le jeu. */
	FriendModsScreen rejoining(Invite invite) {
		preparation = new Preparation(preparation.host(), findings, invite);
		return this;
	}

	/** Si le jeu refuserait de toute façon ce joueur, l'hôte n'attend pas pour rien, et la liste se lit sans limite de temps. */
	@Override
	public void added() {
		if (!preparation.canEnterAnyway()) decline();
	}

	private void decline() {
		answered = true;
		answer.accept(false);
	}

	@Override
	protected void fill() {
		List<Finding> needed = preparation.needed();
		List<Finding> others = preparation.advised();
		text(summary(needed));
		List<Finding> shown = new ArrayList<>(needed);
		if (advised) shown.addAll(others);
		int perPage = AddonsScreen.rows(others.isEmpty() ? LEAST + 1 : LEAST, height);
		for (Finding finding : pageOf(shown, perPage)) line(finding);
		pageButtons(shown, perPage);
		if (!others.isEmpty()) {
			button((advised ? ModText.HIDE_ADVISED : ModText.SHOW_ADVISED).get(others.size()), () -> {
				advised = !advised;
				rebuildWidgets();
			});
		}
		if (preparation.asksModrinth()) text(ModText.LOOK_UP.get().withStyle(ChatFormatting.GRAY));

		Button prepare = button(ModText.PREPARE.get(), CELL, () -> {
			decline();
			preparation.start(this);
		});
		prepare.active = preparation.changing() > 0;
		prepare.setTooltip(Tooltip.create((prepare.active ? ModText.PREPARE_HELP : ModText.NOTHING_CHOSEN).get()));
		row(prepare, PackScreen.button(this, preparation.host(), CELL, this::decline));
		Button back = button(Text.BACK.get(), CELL, this::onClose);
		if (answered || !preparation.canEnterAnyway()) row(back);
		else row(button(ModText.ENTER_ANYWAY.get(), CELL, this::askToEnter), back);
	}

	private Component summary(List<Finding> needed) {
		long blocking = needed.stream().filter(Finding::blocking).count();
		String friend = preparation.friend();
		MutableComponent summary;
		if (needed.stream().allMatch(finding -> finding.kind() == Kind.SETTINGS)) summary = ModText.OTHER_SETTINGS.get(friend);
		else if (needed.stream().allMatch(finding -> finding.kind() == Kind.MISSING)) {
			summary = blocking == 1 ? ModText.MISSING_ONE.get(friend) : ModText.MISSING_MANY.get(blocking, friend);
		} else summary = blocking == 1 ? ModText.CHANGE_ONE.get(friend) : ModText.CHANGE_MANY.get(blocking, friend);
		if (blocking > MANY) summary.append(Text.literal(" ").append(ModText.TOO_MANY.get()).withStyle(ChatFormatting.YELLOW));
		return summary;
	}

	private void line(Finding finding) {
		Action action = Preparation.possible(finding);
		boolean chosen = preparation.isChosen(finding);
		Button choice = button((action != null && chosen ? nameOf(action) : ModText.LEAVE).get(), CHOICE, () -> {
			preparation.toggle(finding);
			rebuildWidgets();
		});
		choice.active = action != null;
		choice.setTooltip(Tooltip.create((action == null ? ModText.NO_ACTION : chosen ? ModText.CLICK_TO_LEAVE : ModText.CLICK_TO_CHANGE).get()));
		Button details = button(Text.literal("?"), DETAILS, () -> go(new FriendModScreen(this, preparation, finding, false)));
		details.setTooltip(Tooltip.create(ModText.DETAILS.get()));
		row(label(preparation.name(finding), finding.blocking() ? ChatFormatting.WHITE : ChatFormatting.GRAY, state(finding), NAME), choice, details);
	}

	private void askToEnter() {
		ServerScreen.ask(this, ModText.ENTER_ANYWAY.get(), ModText.ENTER_RISK.get(preparation.friend()), ModText.ENTER_ANYWAY.get(), () -> answer.accept(true));
	}

	@Override
	public void onClose() {
		decline();
		super.onClose();
	}

	// ---- Partagé avec les autres écrans des mods ----

	/** Le nom local d'un mod que ce joueur a déjà ; sinon celui de la fiche de l'hôte, à vérifier : voir {@link Preparation#name}. */
	static String nameOf(Finding finding) {
		if (finding.kind() == Kind.BLOCK_STATES) return ModText.STATE_BLOCKS.get().getString();
		String name = AddonText.clean(finding.mine() != null ? finding.mine().name() : finding.name(), 60);
		return name.isEmpty() ? AddonText.clean(finding.id(), 60) : name;
	}

	static ModText nameOf(Action action) {
		return switch (action) {
			case INSTALL -> ModText.INSTALL;
			case ENABLE -> ModText.ENABLE;
			case DISABLE -> ModText.DISABLE;
			case REPLACE -> ModText.REPLACE;
		};
	}

	/** Une version telle que la montrer ; elle peut manquer. */
	static String version(String version) {
		String clean = AddonText.clean(version, 24);
		return clean.isEmpty() ? "?" : clean;
	}

	private static String state(Finding finding) {
		return (switch (finding.kind()) {
			case MISSING -> ModText.STATE_MISSING.get();
			case DISABLED -> ModText.STATE_DISABLED.get();
			case OTHER_VERSION -> ModText.STATE_VERSION.get(version(finding.mine().version()), version(finding.host().version()));
			case EXTRA -> ModText.STATE_EXTRA.get();
			case SETTINGS -> ModText.STATE_SETTINGS.get();
			case ADVISED -> ModText.STATE_ADVISED.get();
			case BLOCK_STATES -> ModText.STATE_BLOCKS_HELP.get();
		}).getString();
	}
}
