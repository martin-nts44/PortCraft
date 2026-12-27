package portcraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.network.chat.Component;
import portcraft.client.NewServerScreen.Extra;

/** Ce que Portcraft peut ajouter au nouveau serveur. Rien n'est téléchargé ici : l'écran d'après la liste, avec les licences. */
final class SetupOptionsScreen extends ColumnScreen {
	private final NewServerScreen setup;

	SetupOptionsScreen(NewServerScreen setup) {
		super(SetupText.OPTIONS_TITLE.get(), setup);
		this.setup = setup;
	}

	@Override
	protected void fill() {
		extra(Extra.LUCKPERMS, SetupText.ADD_LUCKPERMS.get(), ServerText.LUCKPERMS_HELP.get());
		extra(Extra.OTHER_VERSIONS, SetupText.ADD_VERSIONS.get(), ServerText.OTHERS_LIMITS.get());
		button(Text.DONE.get(), this::onClose);
	}

	private void extra(Extra extra, Component name, Component help) {
		ServerText missing = setup.missing(extra);
		Checkbox box = Checkbox.builder(name.copy().withStyle(missing == null ? ChatFormatting.WHITE : ChatFormatting.GRAY), font)
				.selected(setup.wants(extra)).onValueChange((changed, value) -> setup.want(extra, value)).build();
		box.active = missing == null;
		row(box);
		text(missing == null ? help.copy().withStyle(ChatFormatting.GRAY) : missing.get().withStyle(ChatFormatting.YELLOW));
	}
}
