package portcraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import portcraft.client.NewServerScreen.Extra;

/** Ce que Portcraft peut ajouter au nouveau serveur. Rien n'est téléchargé ici : l'écran d'après la liste, avec les licences. */
final class SetupOptionsScreen extends ColumnScreen {
	/** En dessous, toutes les explications ne tiendraient pas : elles s'affichent alors au passage de la souris. */
	private static final int ROOMY = 300;

	private final NewServerScreen setup;

	SetupOptionsScreen(NewServerScreen setup) {
		super(SetupText.OPTIONS_TITLE.get(), setup);
		this.setup = setup;
	}

	@Override
	protected void fill() {
		extra(Extra.LUCKPERMS, SetupText.ADD_LUCKPERMS.get(), ServerText.LUCKPERMS_HELP.get());
		extra(Extra.OTHER_VERSIONS, SetupText.ADD_VERSIONS.get(), ServerText.OTHERS_LIMITS.get());
		extra(Extra.SKINS, SetupText.ADD_SKINS.get(), SetupText.SKINS_HELP.get());
		extra(Extra.HORIZONS, SetupText.ADD_HORIZONS.get(), (setup.plugins() ? SetupText.HORIZONS_PLUGIN_HELP : SetupText.HORIZONS_HELP).get());
		button(Text.DONE.get(), this::onClose);
	}

	private void extra(Extra extra, Component name, Component help) {
		ServerText missing = setup.missing(extra);
		Checkbox box = Checkbox.builder(name.copy().withStyle(missing == null ? ChatFormatting.WHITE : ChatFormatting.GRAY), font)
				.selected(setup.wants(extra)).onValueChange((changed, value) -> setup.want(extra, value)).build();
		box.active = missing == null;
		box.setTooltip(Tooltip.create(help));
		row(box);
		if (missing != null) text(missing.get().withStyle(ChatFormatting.YELLOW));
		// Couper la vérification des comptes ne se fait pas sans l'avoir lu.
		else if (height >= ROOMY || extra == Extra.SKINS) text(help.copy().withStyle(ChatFormatting.GRAY));
	}
}
