package portcraft.client;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.client.NewServerScreen.Type;
import portcraft.server.Installer.Choice;

/** Choisir ce que le serveur saura charger, avec une phrase par type. */
final class SetupTypeScreen extends ColumnScreen {
	private static final int ABOUT = 200;
	private static final int BUTTON = 96;

	private final NewServerScreen setup;

	SetupTypeScreen(NewServerScreen setup) {
		super(SetupText.TYPE_TITLE.get(), setup);
		this.setup = setup;
	}

	@Override
	protected void fill() {
		List<Choice> choices = setup.choices();
		Choice best = setup.best();
		for (Choice choice : choices) {
			MutableComponent about = SetupText.about(choice.kind()).get();
			if (choice.equals(best)) about.append(" ").append(SetupText.BEST.get().withStyle(ChatFormatting.GREEN));
			if (!choice.stable()) about.append(" ").append(SetupText.TRIAL.get().withStyle(ChatFormatting.YELLOW));
			Button button = button(SetupText.nameOf(choice.kind()).get(), BUTTON, () -> choose(new Type(choice)));
			button.setTooltip(Tooltip.create(SetupText.MADE_BY.get(choice.brand(), choice.flavor().publisher(), choice.flavor().license())));
			line(about, button);
		}
		// Portcraft n'installe pas lui-même ce type de serveur : une page guide le joueur.
		line(SetupText.ABOUT_BOTH.get(), button(SetupText.KIND_BOTH.get(), BUTTON, () -> go(new SetupHybridScreen(this))));
		Button file = button(SetupText.HAVE_FILE.get(), 148, () -> pickFile(this));
		file.setTooltip(Tooltip.create(SetupText.HAVE_FILE_HELP.get()));
		row(file, button(Text.CANCEL.get(), 148, this::onClose));
	}

	private void line(Component about, Button button) {
		row(new Cell(new MultiLineTextWidget(about, font).setMaxWidth(ABOUT), ABOUT), button);
	}

	private void choose(Type type) {
		setup.choose(type);
		go(setup);
	}

	/** Le joueur montre un serveur qu'il a déjà. L'écran principal le lit, et il n'est copié qu'à la création. */
	void pickFile(ColumnScreen from) {
		go(new PickScreen(from, SetupText.FILE_TITLE.get(), SetupText.FILE_HELP.get(), false, jar -> {
			setup.read(jar);
			go(setup);
		}));
	}
}
