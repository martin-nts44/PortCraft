package portcraft.client;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.Platform;
import portcraft.core.Invite;
import portcraft.mods.Finding;
import portcraft.mods.ModChange;
import portcraft.mods.ModChange.Action;
import portcraft.mods.ModJournal;
import portcraft.mods.ModPlan;
import portcraft.mods.ModPlan.Left;
import portcraft.mods.ModPlan.Move;
import portcraft.mods.ModPlan.Problem;
import portcraft.mods.ModSources.Source;
import portcraft.mods.Rejoin;
import portcraft.server.RunningServer;
import portcraft.server.ServerException;
import portcraft.server.WorldMods;

/** Ce qui va changer dans les mods de ce joueur, exactement, et son dernier mot avant de fermer le jeu. */
final class ModSwapScreen extends PagedScreen {
	/**
	 * Un plan contrôlé d'avance.
	 *
	 * @param plan {@code null} s'il empêcherait le jeu de démarrer, alors expliqué par {@code problems}
	 * @param worlds les mondes solo qui pourraient en souffrir
	 */
	record Checked(ModPlan plan, List<Problem> problems, WorldMods worlds) {
	}

	private static final int NAME = 284;
	private static final int NAME_AND_BUTTON = 200;
	private static final int DETAILS = 20;
	private static final int WHY = 104;
	private static final int LEAST = 3;
	private static final int NAMES_SHOWN = 3;
	/** Cinq secondes, en ticks : un autre mod a sans doute retenu la fermeture du jeu. */
	private static final int LONG_CLOSE = 100;

	private final Checked checked;
	/** {@code null} pour un changement qui ne vient pas d'être choisi : un retour en arrière, ou un nouvel essai. */
	private final Preparation preparation;
	private final String friend;
	private final boolean undo;
	/** Un ou deux fichiers par mod : l'ancien qui part, le nouveau qui arrive. */
	private final Map<String, Move> changes = new LinkedHashMap<>();
	private CompletableFuture<Void> closing;
	private boolean closed;
	/** Depuis combien de ticks le jeu devrait être fermé. */
	private int late;
	private Component problem;
	private Object shown;

	/** @param friend le nom à montrer */
	ModSwapScreen(Screen parent, Checked checked, Preparation preparation, String friend) {
		super(ModText.RECAP_TITLE.get(), parent);
		this.checked = checked;
		this.preparation = preparation;
		this.friend = friend;
		for (Move move : checked.plan.moves()) changes.put(move.id(), move);
		undo = checked.plan.moves().stream().anyMatch(ModSwapScreen::goesBack);
	}

	// ---- Avant de l'ouvrir ----

	/** Contrôle ces changements sans rien toucher. Hors du fil du jeu. */
	static Checked check(List<ModChange> changes, String friend) throws ServerException {
		List<Problem> problems = ModPlan.problems(changes, Platform.modsDirectory(), Platform.loader(), FriendMods.provided());
		if (!problems.isEmpty()) return new Checked(null, problems, null);
		return check(ModPlan.of(changes, Platform.modsDirectory(), friend, Platform.loader(), FriendMods.provided()));
	}

	/** Pour un retour en arrière ou un nouvel essai. S'il n'y a rien à déplacer, c'est fini : inutile de fermer le jeu. Hors du fil du jeu. */
	static Checked settle(ModPlan plan) throws ServerException {
		if (plan.isEmpty()) {
			plan.runAfterGame(RunningServer.java(), FriendMods.folder());
			// Le joueur l'apprend tout de suite : inutile de le lui redire sur l'écran titre.
			ModJournal.last(FriendMods.folder()).seen();
		}
		return check(plan);
	}

	private static Checked check(ModPlan plan) {
		Set<String> leaving = new HashSet<>();
		for (Move move : plan.moves()) if (inMods(move.from()) && !disabled(move.from())) leaving.add(move.id());
		return new Checked(plan, List.of(), leaving.isEmpty() ? new WorldMods(List.of(), false) : WorldMods.of(Platform.gameDirectory().resolve("saves"), leaving));
	}

	/** Le récapitulatif, ou ce qui empêcherait le jeu de démarrer. */
	static Screen of(Screen parent, Checked checked, Preparation preparation) {
		if (checked.plan != null) return new ModSwapScreen(parent, checked, preparation, preparation.friend());
		List<Component> notes = new ArrayList<>(List.of(ModText.PROBLEMS_INTRO.get()));
		for (Problem problem : checked.problems) {
			String name = AddonText.clean(problem.name(), 40);
			String other = AddonText.clean(problem.other(), 40);
			notes.add((switch (problem.trouble()) {
				case NEEDS -> ModText.PROBLEM_NEEDS;
				case WRONG_VERSION -> ModText.PROBLEM_VERSION;
				case CLASH -> ModText.PROBLEM_CLASH;
				case TWICE -> ModText.PROBLEM_TWICE;
			}).get(name, other).withStyle(ChatFormatting.YELLOW));
		}
		return new AddonNoteScreen(parent, ModText.PROBLEMS_TITLE.get(), notes);
	}

	/** Vrai si ce déplacement remet un mod comme avant : un même changement porte le même nom dans les deux sens. */
	private static boolean goesBack(Move move) {
		boolean wasDisabled = disabled(move.from());
		return switch (move.action()) {
			case ENABLE -> !wasDisabled;
			case DISABLE -> wasDisabled;
			case INSTALL -> inMods(move.from());
			case REPLACE -> wasDisabled || !inMods(move.to());
		};
	}

	private static boolean inMods(Path file) {
		return file.getParent().equals(Platform.modsDirectory().toAbsolutePath().normalize());
	}

	private static boolean disabled(Path file) {
		return file.getFileName().toString().endsWith(".disabled");
	}

	// ---- L'écran ----

	@Override
	protected void fill() {
		shown = state();
		if (closing != null) {
			text(ModText.CLOSING.get());
			if (late >= LONG_CLOSE) button(Text.BACK.get(), this::onClose);
			return;
		}
		boolean busy = LocalServers.busy();
		text(problem != null ? problem : busy ? ModText.SERVER_FIRST.get().withStyle(ChatFormatting.YELLOW)
				: undo ? ModText.RECAP_UNDO.get(friend) : ModText.RECAP_INTRO.get());
		List<Move> moves = List.copyOf(changes.values());
		int perPage = AddonsScreen.rows(LEAST, height);
		for (Move move : pageOf(moves, perPage)) line(move);
		pageButtons(moves, perPage);

		List<Left> left = checked.plan.left();
		if (!left.isEmpty()) {
			row(note(ModText.LEFT_ALONE.get(names(left.stream().map(Left::name).toList(), 1)).withStyle(ChatFormatting.YELLOW), NAME_AND_BUTTON),
					button(ModText.LEFT_WHY.get(), WHY, () -> go(leftScreen(this, left))));
		}
		List<Finding> behind = preparation == null ? List.of() : preparation.leftBehind();
		if (!behind.isEmpty()) {
			text(ModText.STILL_BLOCKED.get(names(behind.stream().map(preparation::name).toList())).withStyle(ChatFormatting.RED));
		}
		Component worlds = undo ? null : worlds();
		if (worlds != null) text(worlds);

		Button close = busy ? stopServer() : button((undo ? ModText.CLOSE_AND_UNDO : ModText.CLOSE_AND_PREPARE).get(), WIDE, this::closeGame);
		if (!busy) close.setTooltip(Tooltip.create(ModText.CLOSE_HELP.get()));
		row(close, button(Text.BACK.get(), HALF, this::onClose));
	}

	private Button stopServer() {
		boolean stopping = LocalServers.running().phase() == RunningServer.Phase.STOPPING;
		Button stop = button((stopping ? ModText.SERVER_STOPPING : ModText.STOP_SERVER).get(), WIDE, () -> ServerScreen.stop(this));
		stop.active = !stopping;
		return stop;
	}

	private void line(Move move) {
		String name = AddonText.clean(move.name(), 60);
		Finding finding = preparation == null ? null : preparation.finding(move.id());
		Source source = finding == null ? null : preparation.source(finding);
		boolean arrives = move.action() == Action.INSTALL || move.action() == Action.REPLACE;
		boolean littleKnown = arrives && source != null && source.littleKnown();
		String other = finding == null || !arrives ? null : preparation.otherName(finding);
		// D'abord ce qui compte le plus : la fin d'une ligne trop longue ne se lit que dans l'infobulle.
		String detail = (other == null ? "" : ModText.OTHER_NAME.get(other).getString() + " ") + (littleKnown ? ModText.RECAP_LITTLE_KNOWN.get().getString() + " " : "") + detail(move, finding);
		Cell label = label(name, other != null || littleKnown ? ChatFormatting.YELLOW : ChatFormatting.WHITE, detail, NAME);
		label.widget().setTooltip(Tooltip.create(Text.literal(name + "\n" + detail)));
		if (finding == null) {
			row(label);
			return;
		}
		Button details = button(Text.literal("?"), DETAILS, () -> go(new FriendModScreen(this, preparation, finding, true)));
		details.setTooltip(Tooltip.create(ModText.DETAILS.get()));
		row(label, details);
	}

	private String detail(Move move, Finding finding) {
		if (undo) {
			return (switch (move.action()) {
				case INSTALL -> ModText.BACK_INSTALL;
				case ENABLE -> ModText.BACK_ENABLE;
				case DISABLE -> ModText.BACK_DISABLE;
				case REPLACE -> ModText.BACK_REPLACE;
			}).get().getString();
		}
		String from = finding == null ? "" : preparation.origin(finding);
		return switch (move.action()) {
			case INSTALL -> (finding == null ? ModText.WILL_INSTALL_ONLY.get() : ModText.WILL_INSTALL.get(from)).getString();
			case ENABLE -> ModText.WILL_ENABLE.get().getString();
			case DISABLE -> ModText.WILL_DISABLE.get().getString();
			case REPLACE -> finding == null ? ModText.WILL_REPLACE_ONLY.get().getString() : ModText.WILL_REPLACE.get(FriendModsScreen.version(finding.host().version()),
					FriendModsScreen.version(finding.mine().version()), from).getString();
		};
	}

	private Component worlds() {
		WorldMods worlds = checked.worlds;
		List<String> names = worlds.played();
		if (names.isEmpty()) return worlds.unsure() ? ModText.WORLDS_UNSURE.get().withStyle(ChatFormatting.YELLOW) : null;
		String first = AddonText.clean(names.getFirst(), 24);
		return (names.size() == 1 ? ModText.WORLDS_ONE.get(first) : ModText.WORLDS_MANY.get(first, names.size() - 1)).withStyle(ChatFormatting.YELLOW);
	}

	/** Quelques noms, puis « ... » s'il y en a d'autres. */
	static String names(List<String> all) {
		return names(all, NAMES_SHOWN);
	}

	/** Les premiers noms, et combien il en reste : « Un mod, Un autre (+3) ». */
	static String names(List<String> all, int shown) {
		List<String> names = all.stream().distinct().map(name -> AddonText.clean(name, 24)).toList();
		return names.size() <= shown ? String.join(", ", names) : String.join(", ", names.subList(0, shown)) + " (+" + (names.size() - shown) + ")";
	}

	/** Pourquoi des mods ne sont pas remis comme avant. */
	static Screen leftScreen(Screen parent, List<Left> left) {
		return new AddonNoteScreen(parent, ModText.LEFT_TITLE.get(), reasons(left));
	}

	static List<Component> reasons(List<Left> left) {
		return left.stream().<Component>map(each -> (switch (each.why()) {
			case GONE -> ModText.LEFT_GONE;
			case CHANGED -> ModText.LEFT_CHANGED;
			case TAKEN -> ModText.LEFT_TAKEN;
			case NEEDED -> ModText.LEFT_NEEDED;
		}).get(AddonText.clean(each.name(), 40))).toList();
	}

	static ModText doneName(Action action) {
		return switch (action) {
			case INSTALL -> ModText.DONE_INSTALL;
			case ENABLE -> ModText.DONE_ENABLE;
			case DISABLE -> ModText.DONE_DISABLE;
			case REPLACE -> ModText.DONE_REPLACE;
		};
	}

	// ---- Fermer le jeu ----

	/** Le programme séparé démarre maintenant, et attend la fin du jeu : jusque-là, aucun mod n'a bougé. */
	private void closeGame() {
		problem = null;
		Invite invite = preparation == null ? null : preparation.invite();
		String host = preparation == null ? "" : preparation.host().host();
		boolean french = Text.french();
		closing = LocalServers.later(() -> {
			try {
				checked.plan.runAfterGame(RunningServer.java(), FriendMods.folder(), french);
			} catch (ServerException e) {
				throw new CompletionException(e);
			}
			try {
				if (invite != null) Rejoin.keep(FriendMods.folder(), invite, host);
				else if (undo) Rejoin.forget(FriendMods.folder());
			} catch (IOException e) {
				Sharing.LOGGER.warn("Mods : l'invitation n'est pas gardée ({})", e.getClass().getSimpleName());
			}
			return null;
		});
		rebuildWidgets();
	}

	/** Le programme séparé n'attend plus que la fin du jeu. Si le jeu reste ouvert, il renonce de lui-même sans rien changer. */
	@Override
	public boolean shouldCloseOnEsc() {
		return closing == null || late >= LONG_CLOSE;
	}

	/** Revenir en arrière quand le jeu tarde à se fermer, c'est renoncer : sinon, les mods changeraient quand même à sa fermeture. */
	@Override
	public void onClose() {
		if (late >= LONG_CLOSE) {
			boolean rejoining = preparation != null && preparation.invite() != null;
			LocalServers.later(() -> {
				try {
					checked.plan.cancel();
				} catch (ServerException e) {
					Sharing.LOGGER.warn("Mods : le changement n'a pas pu être annulé ({})", e.reason());
				}
				if (rejoining) Rejoin.forget(FriendMods.folder());
				return null;
			});
		}
		super.onClose();
	}

	private Object state() {
		return LocalServers.busy() ? LocalServers.running().phase() : null;
	}

	@Override
	public void tick() {
		if (closing == null) {
			if (!Objects.equals(shown, state())) rebuildWidgets();
			return;
		}
		if (closed) {
			if (++late == LONG_CLOSE) rebuildWidgets();
			return;
		}
		if (!closing.isDone()) return;
		try {
			closing.join();
			closed = true;
			Sharing.LOGGER.info("Mods : {} fichiers à déplacer, fermeture du jeu", checked.plan.moves().size());
			minecraft.stop();
		} catch (CompletionException e) {
			ServerText why = e.getCause() instanceof ServerException known ? ServerText.of(known.reason()) : ServerText.FILES;
			Sharing.LOGGER.warn("Mods : le changement n'a pas pu être préparé ({})", why);
			problem = why.get().withStyle(ChatFormatting.RED);
			closing = null;
			rebuildWidgets();
		}
	}
}
