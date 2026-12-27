package portcraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.server.Pregeneration;
import portcraft.server.RunningServer;
import portcraft.server.RunningServer.Phase;
import portcraft.server.SavedServer;

/** Créer d'avance le terrain d'un serveur à mods en marche. Voir {@link Pregeneration}. */
final class MapScreen extends ColumnScreen {
	private static final int SIZE = 92;

	private final SavedServer server;
	/** Ce qui vient d'être demandé. */
	private Component news;

	MapScreen(Screen parent, SavedServer server) {
		super(ServerText.MAP.get(), parent);
		this.server = server;
	}

	private boolean ready() {
		RunningServer run = LocalServers.runOf(server);
		return run != null && run.phase() == Phase.READY;
	}

	@Override
	protected void fill() {
		text(ServerText.MAP_WHAT.get());
		text(ServerText.MAP_LIMIT.get().withStyle(ChatFormatting.GRAY));
		if (news != null) text(news);
		row(Pregeneration.RADII.stream().map(this::size).toArray(Button[]::new));
		row(button(ServerText.MAP_STOP.get(), HALF, this::stop), button(Text.BACK.get(), HALF, this::onClose));
	}

	private Button size(int radius) {
		Button size = button(ServerText.MAP_SIZE.get(Pregeneration.side(radius)), SIZE, () -> start(radius));
		size.setTooltip(Tooltip.create(ServerText.MAP_SIZE_HELP.get()));
		return size;
	}

	private void start(int radius) {
		RunningServer run = LocalServers.runOf(server);
		if (run == null || run.phase() != Phase.READY) return;
		// Une préparation à la fois : sans cet arrêt, la nouvelle taille serait refusée.
		run.send(Pregeneration.stop());
		Pregeneration.start(radius, Runtime.getRuntime().availableProcessors()).forEach(run::send);
		tell(ServerText.MAP_STARTED);
	}

	private void stop() {
		RunningServer run = LocalServers.runOf(server);
		if (run == null) return;
		run.send(Pregeneration.stop());
		tell(ServerText.MAP_STOPPED);
	}

	private void tell(ServerText done) {
		news = done.get().withStyle(ChatFormatting.GREEN);
		rebuildWidgets();
	}

	@Override
	public void tick() {
		if (!ready()) onClose();
	}
}
