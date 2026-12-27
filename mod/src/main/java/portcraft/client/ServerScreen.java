package portcraft.client;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.Platform;
import portcraft.server.RunningServer;
import portcraft.server.RunningServer.Phase;
import portcraft.server.SavedServer;
import portcraft.server.Setup;

/** La fiche d'un serveur : le lancer, y inviter des amis, et tout ce qui se règle. */
public final class ServerScreen extends ColumnScreen {
	static final int CELL = 152;
	/** Un arrêt plus long que cela est anormal : le joueur peut alors le forcer. */
	private static final long LONG_STOP = 60;

	private final String id;
	private Object shown;

	public ServerScreen(Screen parent, String serverId) {
		super(ServerText.MY_SERVERS.get(), parent);
		id = serverId;
	}

	private SavedServer server() {
		return LocalServers.book().get(id);
	}

	/** Le nom du serveur, qui peut changer pendant que cet écran est ouvert. */
	@Override
	public Component getTitle() {
		SavedServer server = server();
		return server == null ? super.getTitle() : Text.literal(server.name());
	}

	@Override
	protected void fill() {
		shown = state();
		SavedServer server = server();
		if (server == null) {
			button(Text.BACK.get(), this::onClose);
			return;
		}
		RunningServer run = LocalServers.runOf(server);
		Phase phase = phaseOf(server);
		text(Text.literal(ServerText.describe(server) + " - ").append(ServerText.of(phase)));
		Component mismatch = mismatch(server);
		if (phase == Phase.FAILED) text(ServerText.of(run.failure().reason()).get().withStyle(ChatFormatting.RED));
		else if (mismatch != null) text(mismatch);

		row(playButton(this, server, CELL), stopButton(this, run, CELL));
		Button invite = button(Text.INVITE_FRIENDS.get(), CELL, () -> go(InviteScreen.ofServer(this)));
		if (phase != Phase.READY) disable(invite, ServerText.START_FIRST);
		int waiting = waiting(server);
		row(invite, button(waiting == 0 ? Text.PLAYERS.get() : Text.PLAYERS_ONLY_WAITING.get(waiting).withStyle(ChatFormatting.YELLOW), CELL,
				() -> go(new PlayersScreen(this, server))));
		Button plugins = button(ServerText.PLUGINS.get(), CELL, () -> go(new AddonsScreen(this, server, true)));
		if (!server.kind().plugins()) disable(plugins, ServerText.NO_PLUGINS_HERE);
		Button mods = button(ServerText.MODS.get(), CELL, () -> go(new AddonsScreen(this, server, false)));
		if (!server.kind().mods()) disable(mods, ServerText.NO_MODS_HERE);
		row(plugins, mods);
		row(button(ServerText.SETTINGS.get(), CELL, () -> go(new PropertiesScreen(this, server))), memoryButton(this, server, CELL));
		row(button(ServerText.CONSOLE.get(), HALF, () -> go(new ConsoleScreen(this, server))),
				button(ServerText.MORE.get(), HALF, () -> go(new ServerMoreScreen(this, id))), button(Text.BACK.get(), HALF, this::onClose));
		text(ServerText.STOPS_WITH_GAME.get().withStyle(ChatFormatting.GRAY));
	}

	/** Les amis qui attendent l'accord de l'hôte pour entrer sur ce serveur-ci. */
	private static int waiting(SavedServer server) {
		return Sharing.sharedServer() instanceof SharedServer shared && shared.is(server) ? Sharing.requests().size() : 0;
	}

	// ---- Partagé avec les autres écrans des serveurs ----

	static Phase phaseOf(SavedServer server) {
		RunningServer run = LocalServers.runOf(server);
		return run == null ? Phase.STOPPED : run.phase();
	}

	static void disable(Button button, ServerText why, Object... values) {
		button.active = false;
		button.setTooltip(Tooltip.create(why.get(values)));
	}

	/** « Jouer » fait tout d'un coup ; il devient « Suivre » pendant le démarrage, puis « Rejoindre ». */
	static Button playButton(ColumnScreen screen, SavedServer server, int width) {
		Minecraft minecraft = Minecraft.getInstance();
		return switch (phaseOf(server)) {
			case READY -> {
				Button join = screen.button(Text.JOIN.get(), width, () -> LocalServers.join(minecraft, screen));
				if (minecraft.level != null) disable(join, LocalServers.playing(minecraft) ? ServerText.ALREADY_IN : ServerText.LEAVE_GAME_FIRST);
				yield join;
			}
			case STARTING -> screen.button(ServerText.FOLLOW.get(), width, () -> screen.go(new StartScreen(screen, server.id())));
			default -> {
				Button play = screen.button(ServerText.PLAY.get(), width, () -> screen.go(new StartScreen(screen, server.id())));
				play.setTooltip(Tooltip.create(ServerText.PLAY_HELP.get()));
				yield play;
			}
		};
	}

	/** @param run {@code null} si ce serveur n'a pas été lancé */
	static Button stopButton(ColumnScreen screen, RunningServer run, int width) {
		if (run != null && stuck(run)) {
			return screen.button(ServerText.FORCE_STOP.get().withStyle(ChatFormatting.RED), width, () -> ask(screen, ServerText.FORCE_STOP.get(),
					ServerText.FORCE_ASK.get(), ServerText.FORCE_STOP.get(), run::kill));
		}
		Button stop = screen.button(ServerText.STOP_SERVER.get(), width, () -> stop(screen));
		if (run == null || !run.alive()) disable(stop, ServerText.NOT_RUNNING);
		else if (run.phase().compareTo(Phase.STOPPING) >= 0) disable(stop, ServerText.BEING_STOPPED);
		return stop;
	}

	/** Arrête le serveur en marche, après confirmation si des amis y jouent. */
	static void stop(ColumnScreen screen) {
		int friends = LocalServers.friends(Minecraft.getInstance());
		if (friends == 0) LocalServers.stop();
		else ask(screen, ServerText.STOP_TITLE.get(), friends == 1 ? ServerText.STOP_ONE.get() : ServerText.STOP_MANY.get(friends),
				ServerText.STOP_SERVER.get(), LocalServers::stop);
	}

	static boolean stuck(RunningServer run) {
		return run == LocalServers.running() && run.alive() && run.phase() == Phase.STOPPING && LocalServers.phaseSeconds() >= LONG_STOP;
	}

	static Button memoryButton(ColumnScreen screen, SavedServer server, int width) {
		return screen.button(ServerText.MEMORY_OF.get(ServerText.size(server.memoryMb())), width, () -> screen.go(new MemoryScreen(screen, server.kind(),
				server.memoryMb(), chosen -> LocalServers.change(Minecraft.getInstance(), server, now -> now.withMemory(chosen)))));
	}

	/** Demande confirmation, puis revient à l'écran de départ. L'action peut à son tour en ouvrir un autre. */
	static void ask(ColumnScreen screen, Component title, Component question, Component yes, Runnable action) {
		screen.go(new ConfirmScreen(agreed -> {
			screen.go(screen);
			if (agreed) action.run();
		}, title, question, yes, Text.CANCEL.get()));
	}

	/** Ce qui empêchera sans doute ce joueur d'entrer sur ce serveur, ou {@code null}. */
	static Component mismatch(SavedServer server) {
		String version = server.gameVersion();
		MutableComponent warning = null;
		if (version != null && !Setup.canJoin(Platform.gameVersion(), version)) {
			warning = ServerText.OTHER_VERSION.get(Text.safe(version), Platform.gameVersion());
		} else if (server.kind().mods()) {
			String brand = server.brand().toLowerCase(Locale.ROOT);
			boolean other = switch (Platform.loader()) {
				case "fabric" -> brand.contains("forge");
				case "forge" -> brand.contains("fabric") || brand.contains("quilt") || brand.contains("neoforge");
				default -> brand.contains("fabric") || brand.contains("quilt");
			};
			if (other) warning = ServerText.OTHER_LOADER.get(Text.safe(server.brand()), OtherGameScreen.loaderName(Platform.loader()));
		}
		return warning == null ? null : warning.withStyle(ChatFormatting.YELLOW);
	}

	private Object state() {
		SavedServer server = server();
		RunningServer run = server == null ? null : LocalServers.runOf(server);
		return Arrays.asList(server, run, run == null ? null : run.phase(), run != null && run.alive(), run != null && stuck(run),
				server == null ? 0 : waiting(server),
				minecraft.level == null);
	}

	@Override
	public void tick() {
		if (server() == null) onClose();
		else if (!Objects.equals(shown, state())) rebuildWidgets();
	}
}
