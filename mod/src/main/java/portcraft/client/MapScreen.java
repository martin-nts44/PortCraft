package portcraft.client;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.server.Pregeneration;
import portcraft.server.Pregeneration.Tool;
import portcraft.server.RunningServer;
import portcraft.server.RunningServer.Phase;
import portcraft.server.SavedServer;

/** Créer d'avance le terrain d'un serveur en marche, par sa console. Voir {@link Pregeneration}. */
final class MapScreen extends MapChoiceScreen {
	private final SavedServer server;
	private final List<Tool> tools;
	/** Ce qui vient d'être demandé. */
	private Component news;
	private boolean measured;

	MapScreen(Screen parent, SavedServer server, Tool tool) {
		super(parent, server.directory());
		this.server = server;
		tools = List.of(tool);
	}

	private RunningServer running() {
		RunningServer run = LocalServers.runOf(server);
		return run != null && run.phase() == Phase.READY ? run : null;
	}

	@Override
	protected void fill() {
		measured = measured();
		MapPlan chosen = chosen(tools);
		if (news != null) text(news);
		else text(MapText.WHAT_SERVER.get(chosen.tool().title()));
		if (chosen.tool() == Tool.CHUNKY) text(MapText.SERVER_OLD_CHUNKY.get().withStyle(ChatFormatting.GRAY));
		choices(tools);
		Button start = button(MapText.START.get(), HALF, this::start);
		start.active = fits();
		row(start, button(MapText.STOP.get(), HALF, this::stop));
		button(Text.BACK.get(), this::onClose);
	}

	private void start() {
		RunningServer run = running();
		if (run == null) return;
		MapPlan plan = chosen(tools);
		// Une préparation à la fois : sans cet arrêt, la nouvelle serait refusée.
		Pregeneration.stop(plan.tool()).forEach(run::send);
		// Chunky finit de retirer l'ancienne un instant plus tard. Trop tôt, il retirerait la nouvelle avec elle.
		CompletableFuture.delayedExecutor(plan.tool() == Tool.CHUNKY ? 2 : 0, TimeUnit.SECONDS, minecraft).execute(() -> {
			if (running() != run) return;
			Pregeneration.start(plan.tool(), plan.radius(), plan.effort(), Runtime.getRuntime().availableProcessors()).forEach(run::send);
		});
		tell(MapText.SERVER_STARTED.get());
	}

	private void stop() {
		RunningServer run = running();
		if (run == null) return;
		Pregeneration.stop(tools.getFirst()).forEach(run::send);
		tell(MapText.STOPPED.get());
	}

	private void tell(MutableComponent done) {
		news = done.withStyle(ChatFormatting.GREEN);
		rebuildWidgets();
	}

	@Override
	public void tick() {
		if (running() == null) onClose();
		else if (measured != measured()) rebuildWidgets();
	}
}
