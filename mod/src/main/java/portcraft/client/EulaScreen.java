package portcraft.client;

import java.net.URI;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import portcraft.server.Eula;

/** Le contrat de Minecraft, que seul le joueur peut accepter. Refuser ramène à l'écran précédent, sans rien télécharger ni lancer. */
final class EulaScreen extends ColumnScreen {
	private static final String PRIVACY = "https://privacy.microsoft.com/privacystatement";
	private static final int CELL = 152;
	/** Un double clic sur l'écran d'avant ne doit pas accepter un contrat que le joueur n'a pas encore vu. */
	private static final int READING_TICKS = 30;

	private final Runnable accepted;
	private Button accept;
	private int ticks;

	/** @param accepted appelé après le clic du joueur : à lui d'enregistrer l'accord et d'ouvrir l'écran suivant */
	EulaScreen(Screen parent, Runnable accepted) {
		super(ServerText.EULA_TITLE.get(), parent);
		this.accepted = accepted;
	}

	@Override
	protected void fill() {
		text(ServerText.EULA_INTRO.get());
		text(Text.literal(Eula.LINK + "\n" + PRIVACY).withStyle(ChatFormatting.AQUA));
		row(button(ServerText.EULA_READ.get(), CELL, () -> open(Eula.LINK)), button(ServerText.EULA_PRIVACY.get(), CELL, () -> open(PRIVACY)));
		text(ServerText.EULA_MINOR.get().withStyle(ChatFormatting.YELLOW));
		accept = button(ServerText.EULA_ACCEPT.get(), CELL, accepted);
		accept.active = ticks >= READING_TICKS;
		row(accept, button(Text.REFUSE.get(), CELL, this::onClose));
	}

	/** Le compte ne repart pas de zéro quand le joueur revient d'avoir lu le contrat. */
	@Override
	public void tick() {
		if (ticks < READING_TICKS && ++ticks == READING_TICKS) accept.active = true;
	}

	private void open(String link) {
		ConfirmLinkScreen.confirmLinkNow(this, URI.create(link), true);
	}
}
