package portcraft.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import portcraft.server.Effort;
import portcraft.server.Pregeneration;
import portcraft.server.Pregeneration.Tool;

/** Ce qui se choisit avant de préparer une carte, en solo comme sur un serveur : la taille, la part du processeur, et le mod qui s'en charge. */
abstract class MapChoiceScreen extends ColumnScreen {
	/** Ce qu'il faut laisser libre en plus : le jeu lui-même et le reste du PC écrivent aussi sur ce disque. */
	private static final long SPARE = 1L << 30;

	/** Le dernier choix, gardé jusqu'à la fermeture du jeu. */
	private static int radius = 64;
	private static Effort effort = Effort.GENTLE;

	private Tool tool;
	/** La place libre là où sera la carte. -1 si on ne sait pas. */
	private final CompletableFuture<Long> free;

	/** @param where un dossier du disque qui recevra la carte */
	MapChoiceScreen(Screen parent, Path where) {
		super(MapText.TITLE.get(), parent);
		// Un disque endormi met du temps à répondre.
		free = LocalServers.later(() -> {
			try {
				return Files.getFileStore(where).getUsableSpace();
			} catch (IOException | RuntimeException e) {
				return -1L;
			}
		});
	}

	/** Reprend un choix déjà fait. */
	protected final void show(MapPlan plan) {
		if (plan == null) return;
		tool = plan.tool();
		radius = plan.radius();
		effort = plan.effort();
	}

	protected final MapPlan chosen(List<Tool> tools) {
		return new MapPlan(tool(tools), radius, effort);
	}

	private Tool tool(List<Tool> tools) {
		if (!tools.contains(tool)) tool = tools.getFirst();
		return tool;
	}

	protected final void choices(List<Tool> tools) {
		Button size = button(MapText.SIZE.get(Pregeneration.side(radius)), () -> {
			radius = Pregeneration.next(radius);
			rebuildWidgets();
		});
		size.setTooltip(Tooltip.create(MapText.SIZE_HELP.get(SetupText.size(Pregeneration.bytes(radius)))));
		row(effortButton(this, WIDE, effort, next -> {
			effort = next;
			rebuildWidgets();
		}));
		if (tools.size() < 2) return;
		button(MapText.TOOL.get(tool(tools).title()), () -> {
			tool = tools.get((tools.indexOf(tool) + 1) % tools.size());
			rebuildWidgets();
		}).setTooltip(Tooltip.create(MapText.TOOL_HELP.get()));
	}

	interface Change {
		void to(Effort effort);
	}

	static Button effortButton(ColumnScreen screen, int width, Effort now, Change change) {
		Button button = screen.button(MapText.EFFORT.get(MapText.of(now).get().getString()), width, () -> change.to(now.next()));
		button.setTooltip(Tooltip.create(MapText.help(now).get()));
		return button;
	}

	/** Prévient si la carte ne tient pas sur le disque, et renvoie alors faux. */
	protected final boolean fits() {
		long left = free.getNow(-1L);
		long needed = Pregeneration.bytes(radius);
		if (left < 0 || left >= needed + SPARE) return true;
		text(MapText.NO_ROOM.get(SetupText.size(needed), SetupText.size(left)).withStyle(ChatFormatting.RED));
		return false;
	}

	/** Vrai quand la place libre est connue : l'écran doit alors se refaire une fois. */
	protected final boolean measured() {
		return free.isDone();
	}
}
