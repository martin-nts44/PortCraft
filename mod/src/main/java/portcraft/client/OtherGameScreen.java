package portcraft.client;

import java.util.List;
import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import portcraft.Platform;
import portcraft.mods.Finding;
import portcraft.mods.ModSheet;

/**
 * L'hôte joue avec une autre version de Minecraft, ou avec un autre chargeur et des mods que ce jeu ne peut pas avoir. Portcraft ne
 * traduit rien lui-même : il dit ce qu'il faut, et prépare au besoin une installation à part.
 */
final class OtherGameScreen extends ColumnScreen {
	private static final int CELL = 152;

	private final ModSheet host;
	private final List<Finding> blocking;
	private final Consumer<Boolean> answer;
	/** Vrai si l'hôte sait accueillir la version de ce joueur. */
	private final boolean open;
	/** Vrai une fois l'hôte prévenu que ce joueur n'entrera pas. */
	private boolean declined;

	/** @param answer voir {@link FriendModsScreen} */
	OtherGameScreen(Screen parent, ModSheet host, List<Finding> findings, Consumer<Boolean> answer) {
		super(ModText.OTHER_GAME_TITLE.get(), parent);
		this.host = host;
		this.answer = answer;
		blocking = findings.stream().filter(Finding::blocking).toList();
		open = host.accepts(SharedConstants.getProtocolVersion()) && blocking.isEmpty();
	}

	/** L'hôte n'attend pour rien si l'entrée est impossible. */
	@Override
	public void added() {
		if (!open) decline();
	}

	private void decline() {
		declined = true;
		answer.accept(false);
	}

	@Override
	protected void fill() {
		String theirs = Text.safe(host.gameVersion());
		String mine = Platform.gameVersion();
		if (open) {
			text((SharedConstants.getProtocolVersion() < host.protocol() ? ModText.OLDER : ModText.NEWER).get(theirs, mine));
			// De 1.21.11 à 26.1, le jeu a beaucoup changé.
			if (theirs.startsWith("1.") != mine.startsWith("1.")) text(ModText.FAR_APART.get(theirs).withStyle(ChatFormatting.YELLOW));
			text(ModText.NO_CREATIVE.get().withStyle(ChatFormatting.YELLOW));
			if (declined) text(ModText.JOIN_LATER.get());
			else button(ModText.JOIN_ANYWAY.get(), () -> answer.accept(true));
		} else {
			boolean otherLoader = !host.loader().isEmpty() && !host.loader().equals(Platform.loader());
			if (host.protocol() == SharedConstants.getProtocolVersion()) text(ModText.NEED_LOADER.get(loaderName(host.loader()), loaderName(Platform.loader())));
			else {
				text(ModText.NEED_VERSION.get(theirs, mine));
				if (otherLoader && !blocking.isEmpty()) text(ModText.NEED_LOADER_TOO.get(loaderName(host.loader())));
			}
			if (!blocking.isEmpty()) text(ModText.NEED_MODS.get(ModSwapScreen.names(blocking.stream().map(FriendModsScreen::nameOf).toList())).withStyle(ChatFormatting.GRAY));
			if (PackScreen.available(host)) text(ModText.SEPARATE_OFFER.get());
		}
		row(PackScreen.button(this, host, CELL, this::decline), button(Text.BACK.get(), CELL, this::onClose));
	}

	static String loaderName(String loader) {
		return switch (loader) {
			case "fabric" -> "Fabric";
			case "neoforge" -> "NeoForge";
			case "forge" -> "Forge";
			default -> Text.safe(loader);
		};
	}

	@Override
	public void onClose() {
		decline();
		super.onClose();
	}
}
