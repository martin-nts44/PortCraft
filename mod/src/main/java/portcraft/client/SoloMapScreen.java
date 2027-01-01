package portcraft.client;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.server.Effort;
import portcraft.server.Pregeneration;
import portcraft.server.Pregeneration.Tool;

/** En jeu : préparer la carte autour de soi, et voir où ça en est. Comme tout menu, il met un monde solo en pause, et le travail continue. */
final class SoloMapScreen extends MapChoiceScreen {
	private Object shown;

	SoloMapScreen(Screen parent) {
		super(parent, Minecraft.getInstance().getLevelSource().getBaseDir());
	}

	/** Le bouton du menu pause : où en est la carte. */
	static Component label() {
		if (MapWork.plan() == null) return MapText.TITLE.get();
		return MapText.BUTTON_AT.get(MapWork.percent()).withStyle(ChatFormatting.GREEN);
	}

	@Override
	protected void fill() {
		shown = state();
		if (MapWork.news() != null) text(MapWork.news());
		MapPlan plan = MapWork.plan();
		if (plan == null) choose();
		else follow(plan);
	}

	private void choose() {
		List<Tool> tools = MapWork.tools();
		MapPlan chosen = chosen(tools);
		if (MapWork.news() == null) {
			text(MapText.WHAT_HERE.get(chosen.tool().title()));
			if (chosen.tool() == Tool.DISTANT_HORIZONS) text(MapText.ALREADY_SEEN.get().withStyle(ChatFormatting.GRAY));
		}
		choices(tools);
		boolean fits = fits();
		Button start = button(MapText.START.get(), HALF, () -> {
			MapWork.start(minecraft, chosen(tools));
			rebuildWidgets();
		});
		start.active = fits;
		row(start, button(Text.BACK.get(), HALF, this::onClose));
	}

	private void follow(MapPlan plan) {
		if (MapWork.gettingReady()) {
			text(MapText.GETTING_READY.get());
		} else {
			text(MapText.PROGRESS.get(MapWork.percent(), Pregeneration.side(plan.radius())).withStyle(ChatFormatting.GREEN));
			Component pace = MapWork.pace();
			if (pace != null) text(pace);
		}
		if (minecraft.isPaused()) text(MapText.PAUSED.get().withStyle(ChatFormatting.GRAY));
		row(effortButton(this, WIDE, plan.effort(), next -> {
			MapWork.effort(minecraft, next);
			rebuildWidgets();
		}));
		Button stop = button(MapText.STOP.get(), HALF, () -> {
			MapWork.stop(minecraft);
			rebuildWidgets();
		});
		row(stop, button(Text.BACK.get(), HALF, this::onClose));
		if (plan.effort() != Effort.FULL) return;
		button(MapText.PLAY.get(), () -> {
			MapWork.effort(minecraft, Effort.GENTLE);
			Screens.open(minecraft, null);
		}).setTooltip(Tooltip.create(MapText.PLAY_HELP.get()));
	}

	private Object state() {
		MapPlan plan = MapWork.plan();
		return Arrays.asList(plan, MapWork.news(), measured(), minecraft.isPaused(), plan == null ? 0 : MapWork.percent(), plan != null && MapWork.gettingReady(),
				plan == null ? null : MapWork.pace());
	}

	@Override
	public void tick() {
		if (!minecraft.hasSingleplayerServer()) onClose();
		else if (!Objects.equals(shown, state())) rebuildWidgets();
	}
}
