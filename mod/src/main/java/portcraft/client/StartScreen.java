package portcraft.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.server.Eula;
import portcraft.server.Exposure;
import portcraft.server.Memory;
import portcraft.server.Memory.Advice;
import portcraft.server.RunningServer;
import portcraft.server.RunningServer.Phase;
import portcraft.server.SavedServer;
import portcraft.server.ServerException;
import portcraft.server.ServerException.Reason;
import portcraft.server.Setup;

/**
 * De « Jouer » jusqu'à l'entrée dans le serveur : la place à faire, le contrat de Minecraft, le réseau, la mémoire, puis le démarrage.
 * Quitter cet écran n'arrête pas le serveur.
 */
final class StartScreen extends ColumnScreen {
	private static final int CELL = ServerScreen.CELL;
	private static final int RECHECK_TICKS = 40;

	/** Ce que dit le dossier du serveur, avant de le lancer. */
	private enum Folder { READY, NO_CONTRACT, EXPOSED, GONE, REFUSED, ODD_NAME, UNREADABLE }

	/** Ce qu'il faut faire dans le dossier du serveur avant de le regarder, hors du fil du jeu. */
	private interface Step {
		void run(SavedServer server) throws IOException;
	}

	private final String id;
	private SavedServer server;
	private CompletableFuture<Folder> folder;
	/** Le contrat a déjà été présenté : ne pas y renvoyer sans fin. */
	private boolean contractShown;
	/** La mémoire du PC quand elle ne suffit pas : le joueur doit alors choisir. */
	private Memory lacking;
	private boolean memoryAgreed;
	/** Le serveur que suit cet écran. {@code null} tant qu'il n'est pas lancé. */
	private RunningServer run;
	/** Après un refus, vrai si ce serveur tourne encore sans que ce jeu le suive. */
	private CompletableFuture<Boolean> leftover;
	private int ticks;
	private Object shown;

	StartScreen(Screen parent, String serverId) {
		super(ServerText.MY_SERVERS.get(), parent);
		id = serverId;
		server = LocalServers.book().get(id);
	}

	@Override
	public Component getTitle() {
		return server == null ? super.getTitle() : Text.literal(server.name());
	}

	@Override
	protected void fill() {
		server = LocalServers.book().get(id);
		if (server != null) followIfStarted();
		shown = state();
		if (server == null) {
			button(Text.BACK.get(), this::onClose);
			return;
		}
		MutableComponent trouble = trouble();
		if (run != null) following();
		else if (LocalServers.busy()) waiting(LocalServers.running());
		else if (found() == Folder.EXPOSED) exposed();
		else if (lacking != null) shortOfMemory();
		else if (trouble != null) {
			text(trouble.withStyle(ChatFormatting.RED));
			button(Text.TRY_AGAIN.get(), this::again);
		} else {
			text(ServerText.GETTING_READY.get());
		}
		button((run == null && lacking != null ? Text.CANCEL : Text.BACK).get(), this::onClose);
	}

	/** Un autre serveur tourne, ou celui-ci finit d'enregistrer. La suite vient d'elle-même dès qu'il est arrêté. */
	private void waiting(RunningServer other) {
		if (other.phase().compareTo(Phase.STOPPING) >= 0) {
			saving(other);
			return;
		}
		text(ServerText.OTHER_RUNNING.get(other.server().name()).withStyle(ChatFormatting.YELLOW));
		int friends = LocalServers.friends(minecraft);
		if (friends > 0) text(friends == 1 ? Text.ONE_FRIEND.get() : Text.MANY_FRIENDS.get(friends));
		button(ServerText.STOP_OTHER.get(), () -> ServerScreen.stop(this));
		button(ServerText.OPEN_OTHER.get(), () -> go(new ServerScreen(this, other.server().id())));
	}

	private void saving(RunningServer stopping) {
		text(ServerText.SAVING.get(LocalServers.phaseSeconds()));
		if (ServerScreen.stuck(stopping)) row(ServerScreen.stopButton(this, stopping, CELL));
	}

	/** Le serveur que le joueur avait déjà laisse entrer tout son réseau : peut-être exprès, peut-être sans le savoir. */
	private void exposed() {
		text(ServerText.EXPOSED.get().withStyle(ChatFormatting.YELLOW));
		text(ServerText.EXPOSED_FRIENDS.get());
		Button limit = button(ServerText.EXPOSED_LIMIT.get(), CELL, () -> look(Exposure::limit));
		limit.setTooltip(Tooltip.create(ServerText.EXPOSED_LIMIT_HELP.get()));
		Button leave = button(ServerText.EXPOSED_LEAVE.get(), CELL, () -> look(Exposure::allow));
		leave.setTooltip(Tooltip.create(ServerText.EXPOSED_LEAVE_HELP.get()));
		row(limit, leave);
	}

	private void shortOfMemory() {
		text(ServerText.MEMORY_SHORT.get(ServerText.size(lacking.free()), ServerText.size(Memory.realUse(server.memoryMb())))
				.withStyle(ChatFormatting.YELLOW));
		text(ServerText.MEMORY_RISK.get());
		int fits = (lacking.free() - Memory.realUse(0)) / Memory.STEP * Memory.STEP;
		Button lower = button(ServerText.MEMORY_LOWER.get(ServerText.size(Math.max(Memory.LEAST, fits))), CELL, () -> {
			LocalServers.change(minecraft, server, now -> now.withMemory(fits));
			lacking = null;
		});
		if (fits < Memory.LEAST) {
			ServerScreen.disable(lower, ServerText.MEMORY_NO_ROOM, ServerText.size(Memory.LEAST));
		} else {
			Component help = ServerText.MEMORY_LOWER_HELP.get();
			if (fits < Memory.comfortable(server.kind())) help = Text.literal(help.getString() + "\n").append(ServerText.of(Advice.LOW, server.kind()));
			lower.setTooltip(Tooltip.create(help));
		}
		row(lower, button(ServerText.MEMORY_ANYWAY.get(), CELL, () -> {
			memoryAgreed = true;
			lacking = null;
		}));
	}

	private void following() {
		Button console = button(ServerText.SEE_CONSOLE.get(), CELL, () -> go(new ConsoleScreen(this, server)));
		switch (run.phase()) {
			case STARTING -> {
				int percent = run.percent();
				text(percent < 0 ? ServerText.STARTING.get() : ServerText.STARTING_AT.get(percent));
				text(ServerText.STARTING_SINCE.get(LocalServers.phaseSeconds()).withStyle(ChatFormatting.GRAY));
				text(ServerText.STARTING_MEMORY.get(ServerText.size(Memory.realUse(run.server().memoryMb()))).withStyle(ChatFormatting.GRAY));
				words(ConsoleScreen.lastWords(run), 1);
				Component mismatch = ServerScreen.mismatch(server);
				if (mismatch != null) text(mismatch);
				text(ServerText.STARTING_LEAVE.get());
				row(console, ServerScreen.stopButton(this, run, CELL));
			}
			case READY -> text((minecraft.level == null ? ServerText.ENTERING : ServerText.READY_ELSEWHERE).get().withStyle(ChatFormatting.GREEN));
			case STOPPING -> saving(run);
			case STOPPED -> {
				text(ServerText.STOPPED.get());
				row(console, button(ServerText.PLAY.get(), CELL, this::again));
			}
			case FAILED -> failed(run.failure(), console);
		}
	}

	private void failed(ServerException failure, Button console) {
		Reason reason = failure.reason();
		text(ServerText.of(reason).get().withStyle(ChatFormatting.RED));
		if (reason == Reason.CRASHED) words(ConsoleScreen.message(failure.getMessage()), 2);
		row(console, button(Text.TRY_AGAIN.get(), CELL, this::again));
		if (reason == Reason.MEMORY) row(ServerScreen.memoryButton(this, server, CELL));
		if (reason == Reason.PORT_IN_USE) row(button(ServerText.SETTINGS.get(), CELL, () -> go(new PropertiesScreen(this, server))));
		if (leftOn()) {
			row(button(ServerText.FORCE_STOP.get().withStyle(ChatFormatting.RED), CELL, () -> ServerScreen.ask(this, ServerText.FORCE_STOP.get(),
					ServerText.LEFTOVER_ASK.get(), ServerText.FORCE_STOP.get(), this::forceLeftover)));
		}
	}

	private boolean leftOn() {
		return leftover != null && leftover.isDone() && leftover.join();
	}

	/** Coupe le serveur resté allumé, puis reprend le lancement. */
	private void forceLeftover() {
		Path work = Sharing.directory();
		again();
		look(stuck -> RunningServer.killLeftover(stuck, work));
	}

	/** Ce que dit le serveur lui-même, coupé à ce nombre de lignes environ. */
	private void words(String said, int lines) {
		String part = font.plainSubstrByWidth(said, lines * Math.min(300, width - 20));
		if (!part.isEmpty()) text(Text.literal(part).withStyle(ChatFormatting.GRAY));
	}

	/** Ce que dit le dossier, ou {@code null} tant qu'on ne le sait pas. */
	private Folder found() {
		return folder == null || !folder.isDone() ? null : folder.join();
	}

	/** Ce qui empêche de lancer le serveur, ou {@code null}. */
	private MutableComponent trouble() {
		return switch (found()) {
			case null -> null;
			case READY, EXPOSED -> null;
			case NO_CONTRACT -> contractShown ? ServerText.EULA.get() : null;
			case GONE -> ServerText.FOLDER_GONE.get();
			case REFUSED -> ServerText.FOLDER_REFUSED.get();
			case ODD_NAME -> ServerText.NAME_UNREADABLE.get(Text.safe(Objects.requireNonNullElse(RunningServer.unreadable(server), "")));
			case UNREADABLE -> ServerText.FILES.get();
		};
	}

	/** Reprend tout depuis le début : le joueur a pu changer quelque chose entre-temps. */
	private void again() {
		run = null;
		leftover = null;
		folder = null;
		contractShown = false;
		lacking = null;
		memoryAgreed = false;
		rebuildWidgets();
	}

	/** Lancé d'un autre écran, ou avant d'être revenu sur celui-ci : il suffit de le suivre. */
	private void followIfStarted() {
		RunningServer mine = LocalServers.runOf(server);
		if (run == null && mine != null && mine.phase().compareTo(Phase.STOPPING) < 0) run = mine;
	}

	/** Avance vers le lancement, sans jamais attendre. S'arrête là où le joueur doit choisir. */
	private void prepare() {
		followIfStarted();
		if (run != null || LocalServers.busy()) return;
		if (folder == null) look(untouched -> { });
		Folder found = found();
		if (found == Folder.NO_CONTRACT && !contractShown) {
			contractShown = true;
			// Refuser ramène avant « Jouer », et non ici.
			go(new EulaScreen(parent, () -> {
				// Le joueur vient de cliquer sur « J'accepte » : son accord est noté dans le dossier du serveur.
				look(accepted -> Eula.accept(accepted.directory()));
				go(this);
			}));
			return;
		}
		if (found != Folder.READY || !enoughMemory()) return;
		LocalServers.start(server);
		run = LocalServers.runOf(server);
	}

	/** Fait d'abord ce que le joueur vient de choisir, puis regarde si le dossier est prêt. */
	private void look(Step first) {
		SavedServer looked = server;
		Path directory = looked.directory();
		folder = LocalServers.later(() -> {
			if (!Files.isDirectory(directory)) return Folder.GONE;
			if (Setup.refuses(directory, looked.kind())) return Folder.REFUSED;
			if (RunningServer.unreadable(looked) != null) return Folder.ODD_NAME;
			try {
				first.run(looked);
				if (!Eula.accepted(directory)) return Folder.NO_CONTRACT;
				return Exposure.undecided(looked) ? Folder.EXPOSED : Folder.READY;
			} catch (IOException e) {
				Sharing.LOGGER.warn("Serveurs : fichier non lu ou non écrit avant le démarrage", e);
				return Folder.UNREADABLE;
			}
		}).exceptionally(e -> {
			Sharing.LOGGER.warn("Serveurs : dossier illisible", e);
			return Folder.UNREADABLE;
		});
	}

	/** Si la mémoire manque, regarde de temps en temps : le joueur ferme peut-être d'autres programmes. */
	private boolean enoughMemory() {
		if (memoryAgreed) return true;
		if (lacking != null && ++ticks % RECHECK_TICKS != 0) return false;
		Memory now = Memory.now();
		boolean enough = now.advice(server.kind(), server.memoryMb()) != Advice.TOO_MUCH;
		lacking = enough ? null : now;
		return enough;
	}

	private Object state() {
		RunningServer now = run != null ? run : LocalServers.running();
		Phase phase = now == null ? null : now.phase();
		boolean counting = phase == Phase.STARTING || phase == Phase.STOPPING;
		return Arrays.asList(server, run, phase, counting ? now.percent() : 0, counting ? LocalServers.phaseSeconds() : 0, LocalServers.busy(),
				found(), contractShown, leftOn(), lacking == null ? null : ServerText.size(lacking.free()), minecraft.level == null);
	}

	@Override
	public void tick() {
		server = LocalServers.book().get(id);
		if (server == null) {
			onClose();
			return;
		}
		if (run == null) prepare();
		else if (run.phase() == Phase.READY && run == LocalServers.running()) LocalServers.join(minecraft, parent);
		else if (run.phase() == Phase.FAILED && run.failure().reason() == Reason.WORLD_IN_USE && leftover == null) {
			SavedServer refused = server;
			Path work = Sharing.directory();
			leftover = LocalServers.later(() -> RunningServer.stillRunning(refused, work));
		}
		// L'étape suivante a pu ouvrir un autre écran.
		if (Screens.current(minecraft) == this && !Objects.equals(shown, state())) rebuildWidgets();
	}
}
