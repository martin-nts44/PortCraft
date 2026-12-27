package portcraft.client;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.client.NewServerScreen.Type;
import portcraft.server.Installer.Flavor;
import portcraft.server.Setup;
import portcraft.server.Setup.Program;

/** Avant la création : ce qui va être téléchargé, qui l'a fait, et ce qu'il faut savoir. */
final class SetupReadyScreen extends ColumnScreen {
	private static final int ABOUT = 216;

	private final Type type;
	private final boolean luckPerms;
	private final boolean otherVersions;
	private final boolean agreed;
	private final Component warning;
	private final Runnable next;

	/**
	 * @param agreed vrai si le contrat de Minecraft est déjà accepté pour ce serveur
	 * @param warning {@code null} s'il n'y a rien à signaler
	 */
	SetupReadyScreen(Screen parent, Type type, boolean luckPerms, boolean otherVersions, boolean agreed, Component warning, Runnable next) {
		super(SetupText.READY_TITLE.get(), parent);
		this.type = type;
		this.luckPerms = luckPerms;
		this.otherVersions = otherVersions;
		this.agreed = agreed;
		this.warning = warning;
		this.next = next;
	}

	@Override
	protected void fill() {
		if (type.jar() != null) ownFile();
		List<Program> programs = grouped(Setup.programs(type.choice(), type.kind(), type.brand(), luckPerms, otherVersions));
		boolean mojang = type.choice() != null && type.choice().flavor() == Flavor.VANILLA;
		if (mojang) text(SetupText.READY_MOJANG.get());
		else if (!programs.isEmpty()) text(SetupText.READY_INTRO.get());
		programs.forEach(this::program);
		// D'un seul tenant : séparées, ces remarques ne tiendraient pas sur un petit écran.
		MutableComponent remarks = SetupText.READY_MINECRAFT.get();
		if (!agreed) remarks.append(" ").append(SetupText.READY_AGREEMENT.get());
		if (type.kind().plugins()) remarks.append(" ").append(SetupText.READY_STATISTICS.get());
		text(remarks.withStyle(ChatFormatting.GRAY));
		if (warning != null) text(warning);
		row(button(SetupText.CONTINUE.get(), HALF, next), button(Text.BACK.get(), HALF, this::onClose));
	}

	/** Les outils d'une même équipe, sous la même licence, tiennent sur une seule ligne. */
	private static List<Program> grouped(List<Program> programs) {
		Map<List<String>, Program> lines = new LinkedHashMap<>();
		for (Program program : programs) {
			lines.merge(List.of(program.publisher(), program.license()), program,
					(first, next) -> new Program(first.name() + ", " + next.name(), first.publisher(), first.license(), first.page()));
		}
		return List.copyOf(lines.values());
	}

	/** Ce qu'on sait du fichier choisi par le joueur : le reste, c'est à lui d'en juger. */
	private void ownFile() {
		String version = type.gameVersion();
		text(SetupText.READY_OWN.get(AddonText.clean(type.jar().getFileName().toString(), 40)).append(" ")
				.append(version == null ? SetupText.READY_OWN_NO_VERSION.get() : SetupText.READY_OWN_VERSION.get(Text.safe(version))));
		Program maker = Setup.maker(type.brand());
		if (maker == null) text(SetupText.READY_OWN_UNKNOWN.get(Text.safe(type.brand())).withStyle(ChatFormatting.YELLOW));
		else program(maker);
	}

	private void program(Program program) {
		Button page = button(SetupText.PAGE.get(), 80, () -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(program.page())));
		page.setTooltip(Tooltip.create(Text.literal(program.page())));
		row(new Cell(new MultiLineTextWidget(SetupText.MADE_BY.get(program.name(), program.publisher(), program.license()), font).setMaxWidth(ABOUT), ABOUT), page);
	}
}
