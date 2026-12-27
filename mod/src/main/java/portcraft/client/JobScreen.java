package portcraft.client;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.server.Progress;
import portcraft.server.ServerException;

/** Un travail long, fait hors du fil du jeu, avec son avancement et un bouton pour l'annuler. */
final class JobScreen<T> extends ColumnScreen {
	interface Work<T> {
		T run(Progress progress) throws ServerException;
	}

	private final Progress progress = new Progress();
	private final CompletableFuture<T> result = new CompletableFuture<>();
	private final Work<T> work;
	private final Consumer<T> done;
	private Thread worker;
	private ServerException failure;
	/** Ce que le joueur doit en savoir. */
	private ServerText why;
	private Object shown;

	/** @param done appelé sur le fil du jeu si tout a réussi : c'est à lui d'ouvrir l'écran suivant */
	JobScreen(Screen parent, Component title, Work<T> work, Consumer<T> done) {
		super(title, parent);
		this.work = work;
		this.done = done;
	}

	@Override
	protected void fill() {
		if (worker == null) {
			worker = Thread.ofPlatform().daemon().name("portcraft-travail").unstarted(this::work);
			worker.start();
		}
		shown = state();
		if (failure != null) {
			text(why.get().withStyle(ChatFormatting.RED));
			button(Text.BACK.get(), this::onClose);
			return;
		}
		text(ServerText.of(progress));
		button(Text.CANCEL.get(), this::onClose);
	}

	private void work() {
		try {
			result.complete(work.run(progress));
		} catch (ServerException | RuntimeException | LinkageError | VirtualMachineError e) {
			result.completeExceptionally(e);
		}
	}

	private Object state() {
		return Objects.hash(progress.step(), progress.detail(), progress.percent());
	}

	@Override
	public void tick() {
		if (failure != null) return;
		if (!result.isDone()) {
			if (!Objects.equals(shown, state())) rebuildWidgets();
			return;
		}
		try {
			done.accept(result.join());
		} catch (CompletionException e) {
			failure = e.getCause() instanceof ServerException known ? known
					: new ServerException(ServerException.Reason.FILES, "imprévu", e.getCause());
			why = e.getCause() instanceof OutOfMemoryError ? ServerText.GAME_MEMORY : ServerText.of(failure.reason());
			if (failure.reason() != ServerException.Reason.CANCELLED) Sharing.LOGGER.warn("Serveurs : échec {}", failure.reason(), failure);
			rebuildWidgets();
		}
	}

	/** Quitter l'écran, par le bouton ou par Échap, annule le travail. */
	@Override
	public void onClose() {
		progress.cancel();
		if (!result.isDone()) worker.interrupt();
		super.onClose();
	}
}
