package portcraft.client;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.server.Effort;
import portcraft.server.Pregeneration;
import portcraft.server.Pregeneration.Tool;

/** Avant de créer un monde : préparer ou non sa carte dès l'arrivée. */
final class NewWorldMapScreen extends MapChoiceScreen {
	private boolean wanted = MapPlan.next() != null;
	private boolean measured;

	NewWorldMapScreen(Screen parent) {
		super(parent, Minecraft.getInstance().getLevelSource().getBaseDir());
		show(MapPlan.next());
	}

	/** Le bouton de l'écran de création : « Préparer la carte : non », ou la taille choisie. */
	static Component label() {
		MapPlan plan = MapPlan.next();
		if (plan == null) return MapText.FOR_NEW.get(Text.NO.get().getString());
		int side = Pregeneration.side(plan.radius());
		return MapText.FOR_NEW.get(side + " x " + side).withStyle(ChatFormatting.GREEN);
	}

	@Override
	protected void fill() {
		measured = measured();
		List<Tool> tools = MapWork.tools();
		MapPlan chosen = chosen(tools);
		text(MapText.WHAT_NEW.get(chosen.tool().title()));
		button(MapText.FOR_NEW.get((wanted ? Text.YES : Text.NO).get().getString()), () -> {
			wanted = !wanted;
			rebuildWidgets();
		});
		boolean fits = true;
		if (wanted) {
			choices(tools);
			// L'outil a pu être remplacé par un autre présent.
			chosen = chosen(tools);
			fits = fits();
			if (chosen.effort() == Effort.FULL) text(MapText.FULL_NEW.get().withStyle(ChatFormatting.GRAY));
		}
		MapPlan.next(wanted && fits ? chosen : null);
		button(Text.DONE.get(), this::onClose);
	}

	@Override
	public void tick() {
		if (measured != measured()) rebuildWidgets();
	}
}
