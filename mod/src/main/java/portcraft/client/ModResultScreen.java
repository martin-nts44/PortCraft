package portcraft.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.mods.ModChange.Action;
import portcraft.mods.ModJournal;
import portcraft.mods.ModJournal.State;
import portcraft.mods.ModPlan.Left;
import portcraft.mods.ModPlan.Move;
import portcraft.mods.Rejoin;
import portcraft.server.ServerException;

/** Au lancement du jeu : ce qui a changé dans les mods, ce qui n'a pas pu changer et pourquoi, et de quoi rejoindre l'ami. */
final class ModResultScreen extends ColumnScreen {
	private static final int CELL = 152;
	private static final int NOTE = 200;
	private static final int WHY = 104;

	private final FriendMods.Status status;

	ModResultScreen(Screen parent, FriendMods.Status status) {
		super((switch (status.journal().state()) {
			case DONE -> ModText.RESULT_DONE;
			case UNDONE -> ModText.RESULT_UNDONE;
			case HALF_DONE -> ModText.RESULT_HALF;
			default -> ModText.RESULT_FAILED;
		}).get(), parent);
		this.status = status;
	}

	@Override
	protected void fill() {
		ModJournal journal = status.journal();
		switch (journal.state()) {
			case DONE -> done(journal);
			case UNDONE -> {
				text((journal.left().isEmpty() ? ModText.AS_BEFORE : ModText.AS_BEFORE_BUT).get());
				left(journal.left());
				button(ModText.CONTINUE.get(), this::onClose);
			}
			case HALF_DONE -> {
				text((journal.lost().isEmpty() ? ModText.HALF_DONE.get() : ModText.HALF_DONE_NAMES.get(ModSwapScreen.names(journal.lost()))).withStyle(ChatFormatting.RED));
				tryAgain(ModText.FINISH.get());
			}
			default -> {
				text(why(journal).withStyle(ChatFormatting.YELLOW));
				if (!journal.lost().isEmpty()) text(ModText.LEFT_YOURS.get(ModSwapScreen.names(journal.lost())).withStyle(ChatFormatting.GRAY));
				tryAgain(Text.TRY_AGAIN.get());
			}
		}
	}

	private void done(ModJournal journal) {
		for (Action action : Action.values()) {
			List<String> names = journal.moves().stream().filter(move -> move.action() == action).map(Move::name).toList();
			if (!names.isEmpty()) text(ModText.THIS_CHOICE.get(ModSwapScreen.doneName(action).get().getString(), ModSwapScreen.names(names)).withStyle(ChatFormatting.GRAY));
		}
		if (!status.reverted().isEmpty()) {
			text(ModText.REVERTED.get(ModSwapScreen.names(status.reverted())).withStyle(ChatFormatting.YELLOW));
		}
		if (FriendMods.kept() == null) text(ModText.INVITE_GONE.get());
		else row(rejoinButton(this, parent));
		Button next = button(ModText.CONTINUE.get(), HALF, this::onClose);
		if (FriendMods.changed() == null) row(next);
		else row(undoButton(this), next);
	}

	private void left(List<Left> left) {
		if (left.isEmpty()) return;
		row(note(ModText.LEFT_ALONE.get(ModSwapScreen.names(left.stream().map(Left::name).toList(), 1)).withStyle(ChatFormatting.YELLOW), NOTE),
				button(ModText.LEFT_WHY.get(), WHY, () -> go(ModSwapScreen.leftScreen(this, left))));
	}

	/** Un nouvel essai repart du dossier tel qu'il est maintenant, et repasse par le récapitulatif. */
	private void tryAgain(Component label) {
		ModJournal journal = status.journal();
		row(button(label, CELL, () -> go(new JobScreen<>(this, ModText.CHECKING.get(), progress -> retry(journal),
				checked -> go(checked == null ? new AddonNoteScreen(this, ModText.RESULT_FAILED.get(), List.of(ModText.NOT_MISSING.get()))
						: recap(this, checked, ModText.friend(journal.friend())))))), button(ModText.CONTINUE.get(), CELL, this::onClose));
	}

	/** {@code null} si un mod téléchargé a disparu ou changé : seul un nouveau passage chez l'ami le reprendra. Hors du fil du jeu. */
	private static ModSwapScreen.Checked retry(ModJournal journal) throws ServerException {
		try {
			return ModSwapScreen.settle(journal.retry(FriendMods.provided()));
		} catch (ServerException e) {
			if (e.reason() != ServerException.Reason.CHECKSUM_MISMATCH) throw e;
			return null;
		}
	}

	private static MutableComponent why(ModJournal journal) {
		if (journal.state() == State.NOT_RUN) return ModText.NOT_RUN.get();
		return (switch (journal.cause()) {
			case GAME_OPEN -> ModText.NOT_GAME_OPEN;
			case OTHER_GAME -> ModText.NOT_OTHER_GAME;
			case BUSY -> ModText.NOT_BUSY;
			case MISSING -> ModText.NOT_MISSING;
			case DISK -> ModText.NOT_DISK;
			case INTERRUPTED -> ModText.NOT_INTERRUPTED;
			case NONE, CHANGED, REPLACED, CANCELLED -> ModText.NOT_CHANGED;
		}).get();
	}

	/** Revenir chez l'hôte avec l'invitation gardée, qui ne sert qu'une fois. À ne montrer que si {@link FriendMods#kept} n'est pas {@code null}. */
	static Button rejoinButton(ColumnScreen from, Screen parent) {
		Rejoin kept = FriendMods.kept();
		Button join = from.button(ModText.JOIN_AGAIN.get(ModText.friend(kept.friend())), WIDE, () -> {
			FriendMods.forgetInvite();
			from.go(new JoinScreen(parent, kept.invite().encode()));
		});
		join.setTooltip(Tooltip.create(ModText.JOIN_AGAIN_HELP.get()));
		return join;
	}

	/** Remettre les mods comme avant, depuis n'importe quel écran. À ne montrer que si {@link FriendMods#changed} n'est pas {@code null}. */
	static Button undoButton(ColumnScreen from) {
		ModJournal journal = FriendMods.changed();
		Button undo = from.button(ModText.UNDO.get(), WIDE, () -> from.go(new JobScreen<>(from, ModText.CHECKING.get(), progress -> ModSwapScreen.settle(journal.undo(FriendMods.provided())),
				checked -> from.go(recap(from, checked, FriendMods.changedFor())))));
		undo.setTooltip(Tooltip.create(ModText.UNDO_HELP.get(FriendMods.changedFor())));
		return undo;
	}

	/** Ce qui va être remis ou refait, ou l'annonce qu'il n'y a plus rien à faire. */
	private static Screen recap(Screen parent, ModSwapScreen.Checked checked, String friend) {
		if (!checked.plan().isEmpty()) return new ModSwapScreen(parent, checked, null, friend);
		FriendMods.read();
		List<Left> left = checked.plan().left();
		List<Component> notes = new ArrayList<>(List.of((left.isEmpty() ? ModText.ALREADY_BACK : ModText.AS_BEFORE_BUT).get()));
		notes.addAll(ModSwapScreen.reasons(left));
		return new AddonNoteScreen(parent, ModText.RESULT_UNDONE.get(), notes);
	}
}
