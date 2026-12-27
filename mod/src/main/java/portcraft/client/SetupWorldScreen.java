package portcraft.client;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelSummary;
import portcraft.server.ServerException;
import portcraft.server.Worlds;

/** Choisir le monde du serveur : un neuf, ou une sauvegarde solo, qui sera copiée. */
final class SetupWorldScreen extends PagedScreen {
	private static final int PER_PAGE = 4;
	private static final int ENTRY = 308;

	private final Consumer<LevelSummary> choice;
	/** Donne {@code null} si les mondes n'ont pas pu être lus. */
	private CompletableFuture<List<LevelSummary>> worlds;
	/** Mesurés l'un après l'autre, hors du fil du jeu : un gros monde compte des milliers de fichiers. */
	private final Map<String, Long> sizes = new ConcurrentHashMap<>();
	private volatile boolean closed;
	private boolean shown;
	private int shownSizes;

	/** @param choice reçoit {@code null} pour un monde neuf ; l'écran précédent s'ouvre ensuite */
	SetupWorldScreen(Screen parent, Consumer<LevelSummary> choice) {
		super(SetupText.WORLD_TITLE.get(), parent);
		this.choice = choice;
	}

	@Override
	protected void fill() {
		if (worlds == null) read(minecraft.getLevelSource());
		shown = worlds.isDone();
		shownSizes = sizes.size();
		text(SetupText.WORLD_INTRO.get());
		if (!shown) {
			text(SetupText.WORLD_READING.get().withStyle(ChatFormatting.GRAY));
		} else {
			List<LevelSummary> all = worlds.join();
			if (all == null) text(SetupText.WORLDS_UNREADABLE.get().withStyle(ChatFormatting.RED));
			else if (all.isEmpty()) text(SetupText.NO_WORLD.get().withStyle(ChatFormatting.GRAY));
			else {
				for (LevelSummary world : pageOf(all, PER_PAGE)) world(world);
				pageButtons(all, PER_PAGE);
			}
		}
		row(button(SetupText.BRAND_NEW.get(), HALF, () -> choose(null)), button(Text.CANCEL.get(), HALF, this::onClose));
	}

	private void world(LevelSummary world) {
		Long size = sizes.get(world.getLevelId());
		String details = SetupText.date(world.getLastPlayed()) + (size == null ? "" : ", " + SetupText.size(size));
		SetupText problem = problem(world);
		Button button = button(Text.literal(Text.safe(world.getLevelName())).append(Text.literal("  " + details).withStyle(ChatFormatting.GRAY)), ENTRY,
				() -> choose(world));
		if (problem != null) {
			button.active = false;
			button.setTooltip(Tooltip.create(problem.get()));
		}
		row(button);
	}

	private void choose(LevelSummary world) {
		choice.accept(world);
		onClose();
	}

	/** Pourquoi ce monde ne peut pas être copié, ou {@code null}. */
	private static SetupText problem(LevelSummary world) {
		// Sans réglages, c'est un monde abîmé ou un raccourci : les questions suivantes n'auraient pas de réponse.
		if (world.getSettings() == null) return SetupText.WORLD_DAMAGED;
		if (world.isLocked()) return SetupText.WORLD_OPEN;
		if (world.isDowngrade()) return SetupText.WORLD_NEWER;
		if (world.requiresManualConversion()) return SetupText.WORLD_OLD;
		return world.isCompatible() ? null : SetupText.WORLD_DAMAGED;
	}

	private void read(LevelStorageSource source) {
		worlds = LocalServers.later(source::findLevelCandidates).thenCompose(source::loadLevelSummaries)
				.exceptionally(failure -> {
					Sharing.LOGGER.warn("Serveurs : mondes solo illisibles", failure);
					return null;
				});
		LocalServers.later(() -> measure(source, worlds.join()));
	}

	private Void measure(LevelStorageSource source, List<LevelSummary> all) {
		if (all != null) for (LevelSummary world : all) {
			if (closed) break;
			try {
				sizes.put(world.getLevelId(), Worlds.size(source.getLevelPath(world.getLevelId())));
			} catch (ServerException e) {
				// Sans sa taille, un monde peut quand même être choisi.
			}
		}
		return null;
	}

	@Override
	public void tick() {
		if (shown != worlds.isDone() || shownSizes != sizes.size()) rebuildWidgets();
	}

	@Override
	public void removed() {
		closed = true;
	}
}
