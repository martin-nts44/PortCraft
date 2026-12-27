package portcraft.client;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.server.Found;
import portcraft.server.Inspector;
import portcraft.server.RunningServer;
import portcraft.server.RunningServer.Phase;
import portcraft.server.SavedServer;

/** Les serveurs du joueur : un clic pour jouer, un autre pour tout régler. */
public final class ServersScreen extends PagedScreen {
	private static final int PER_PAGE = 4;
	private static final int ENTRY = 232;
	private static final int PLAY = 72;
	private static final int CELL = 152;
	private static final int MAX_NAME = 40;

	private Object shown;

	/** @param installed faux si le .jar est posé parmi d'autres fichiers : le lancer là y répandrait ceux du serveur */
	private record Seen(Found found, boolean installed) {
	}

	public ServersScreen(Screen parent) {
		super(ServerText.MY_SERVERS.get(), parent);
	}

	@Override
	protected void fill() {
		shown = state();
		List<SavedServer> servers = LocalServers.book().all();
		Path damaged = LocalServers.book().damaged();
		if (servers.isEmpty()) {
			text(ServerText.NO_SERVER.get());
			text(damaged == null ? ServerText.NOT_A_WORLD.get() : ServerText.LIST_DAMAGED_HELP.get(damaged.getFileName()).withStyle(ChatFormatting.YELLOW));
		}
		for (SavedServer server : pageOf(servers, PER_PAGE)) {
			Phase phase = ServerScreen.phaseOf(server);
			Component label = Text.literal(server.name()).append(Text.literal(" - " + ServerText.describe(server) + " - ").withStyle(ChatFormatting.GRAY))
					.append(ServerText.of(phase));
			Button entry = button(label, ENTRY, () -> go(new ServerScreen(this, server.id())));
			row(entry, ServerScreen.playButton(this, server, PLAY));
		}
		pageButtons(servers, PER_PAGE);
		row(button(ServerText.ADD_SERVER.get(), CELL, () -> go(new PickScreen(this, ServerText.ADD_SERVER.get(), ServerText.ADD_HELP.get(), true, this::read))),
				button(ServerText.CREATE_SERVER.get(), CELL, () -> go(new NewServerScreen(this, false))));
		text(ServerText.DROP_HINT.get().withStyle(ChatFormatting.GRAY));
		button(Text.BACK.get(), this::onClose);
	}

	/** Reconnaît ce que le joueur vient de montrer. En cas d'échec, il revient là où il l'a choisi. */
	private void read(Path choice) {
		go(new JobScreen<>(Screens.current(minecraft), ServerText.READING_SERVER.get(), progress -> {
			Found found = Inspector.inspect(choice);
			return new Seen(found, Inspector.looksInstalled(found.directory()));
		}, this::seen));
	}

	private void seen(Seen seen) {
		Found found = seen.found;
		List<String> program = found.launch().program();
		if (seen.installed || !program.get(0).equals("-jar") || LocalServers.book().in(found.directory()) != null) {
			add(found);
			return;
		}
		Path jar = found.directory().resolve(program.get(1));
		go(new SetupNoticeScreen(this, ServerText.ADD_SERVER.get(),
				List.of(ServerText.LOOSE_JAR.get(shorten(jar.getFileName()), shorten(found.directory().getFileName()))),
				new SetupNoticeScreen.Action(ServerText.LOOSE_COPY.get(), () -> go(NewServerScreen.withFile(this, jar))),
				new SetupNoticeScreen.Action(ServerText.LOOSE_KEEP.get(), () -> add(found)),
				new SetupNoticeScreen.Action(Text.BACK.get(), () -> go(this))));
	}

	private void add(Found found) {
		go(new ServerScreen(this, LocalServers.add(minecraft, found).id()));
	}

	/** @param name {@code null} pour la racine d'un disque */
	private static String shorten(Path name) {
		String text = String.valueOf(name == null ? "/" : name).replaceAll("[\\p{C}§]", "");
		return text.length() <= MAX_NAME ? text : text.substring(0, MAX_NAME) + "...";
	}

	/** Un dossier ou un fichier déposé sur la fenêtre du jeu. */
	@Override
	public void onFilesDrop(List<Path> files) {
		if (!files.isEmpty()) read(files.get(0));
	}

	private Object state() {
		RunningServer running = LocalServers.running();
		return Arrays.asList(LocalServers.book().all(), running == null ? null : running.phase());
	}

	@Override
	public void tick() {
		if (!Objects.equals(shown, state())) rebuildWidgets();
	}
}
