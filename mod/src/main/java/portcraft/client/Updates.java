package portcraft.client;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import portcraft.Platform;
import portcraft.mods.ModJournal;
import portcraft.mods.ModJournal.State;
import portcraft.mods.ModPlan;
import portcraft.roles.Settings;
import portcraft.server.Releases;
import portcraft.server.Releases.Release;
import portcraft.server.RunningServer;
import portcraft.server.ServerException;

/**
 * Portcraft se met à jour seul : il regarde une fois par lancement si une nouvelle version est publiée, la télécharge pendant que le joueur joue, et la
 * met à sa place une fois le jeu fermé, car Windows refuse de toucher à un mod chargé. Tout se passe sur le fil principal du jeu, sauf mention
 * contraire.
 */
public final class Updates {
	/** Le banc d'essai n'a rien à demander à GitHub. */
	private static final boolean OFF = "non".equals(System.getProperty("portcraft.maj"));

	/**
	 * Ce qui attend la fin du jeu.
	 *
	 * @param version téléchargée et contrôlée, ou {@code null} s'il ne reste qu'à finir une mise à jour coupée en plein travail
	 */
	private record Ready(String version, ModPlan plan) {
	}

	/** Vrai une fois que le jeu a fini de démarrer. */
	private static boolean started;
	private static CompletableFuture<Ready> looking;
	/** {@code null} s'il n'y a rien à installer. */
	private static Ready ready;
	/** La version que ce lancement vient d'étrenner, tant que le joueur ne l'a pas su. */
	private static volatile String installed;

	private Updates() {
	}

	/** Au lancement du jeu. Rend la main aussitôt. */
	static void start() {
		if (!OFF) ModJournal.gameStarted(folder());
	}

	/** Appelé à chaque tick du jeu. */
	public static void tick(Minecraft minecraft) {
		if (OFF) return;
		if (!started && (minecraft.level != null || Screens.current(minecraft) instanceof TitleScreen)) {
			started = true;
			look();
		}
		String done = installed;
		if (done != null) {
			installed = null;
			Toasts.show(minecraft, Text.PORTCRAFT.get(), Text.UPDATE_DONE.get(done));
		}
		if (looking == null || !looking.isDone()) return;
		try {
			ready = looking.join();
			if (version() != null) Toasts.show(minecraft, Text.PORTCRAFT.get(), Text.UPDATE_READY.get(ready.version));
		} catch (CompletionException e) {
			// Sans Internet, ou rangé autrement par le lanceur : on réessaiera au prochain lancement.
			Sharing.LOGGER.info("Mise à jour : impossible cette fois ({})", Sharing.withoutAddresses(String.valueOf(e.getCause().getMessage())));
		}
		looking = null;
	}

	private static void look() {
		looking = LocalServers.later(() -> {
			try {
				ModJournal last = ModJournal.last(folder());
				if (last.state() == State.HALF_DONE) {
					Sharing.LOGGER.warn("Mise à jour : la dernière a été coupée ({}), elle sera finie quand le jeu se fermera", last.cause());
					return new Ready(null, last.retry(FriendMods.provided()));
				}
				if (last.isNew()) settle(last);
				return Settings.updateAlone() ? prepare(last) : null;
			} catch (ServerException e) {
				throw new CompletionException(e);
			}
		});
	}

	/** Ce qu'est devenue la mise à jour précédente, une seule fois. Hors du fil du jeu. */
	private static void settle(ModJournal last) {
		last.seen();
		Sharing.LOGGER.info("Mise à jour : la dernière est {} ({})", last.state(), last.cause());
		Path mine = Platform.modJar();
		// Sinon, le lanceur ou le joueur a déjà remis l'ancienne.
		if (last.state() != State.DONE || mine == null || last.moves().stream().noneMatch(move -> move.to().getFileName().equals(mine.getFileName()))) return;
		installed = Platform.modVersion();
		// Elle a démarré : l'ancienne ne servira plus.
		last.dropReplaced();
	}

	/** Hors du fil du jeu. {@code null} s'il n'y a rien de nouveau. */
	private static Ready prepare(ModJournal last) throws ServerException {
		Path mine = Platform.modJar();
		if (mine == null) return null;
		Release release = Releases.newer(Platform.modVersion(), Platform.loader(), Platform.gameVersion());
		if (release == null) return null;
		if (last.state() == State.DONE && last.moves().stream().anyMatch(move -> move.from().getFileName().toString().equals(release.file()))) {
			// Déjà installée une fois, puis remise à l'ancienne par le lanceur ou le joueur : ne pas recommencer à chaque lancement.
			Sharing.LOGGER.info("Mise à jour : la {} a été retirée, elle n'est pas remise", release.version());
			return null;
		}
		Path jar = Releases.download(release, ModPlan.waiting(folder()));
		ModPlan plan = ModPlan.update(mine, jar, release.version(), Platform.modsDirectory(), Platform.loader(), FriendMods.provided());
		Sharing.LOGGER.info("Mise à jour : la {} est prête, elle s'installera quand le jeu se fermera", release.version());
		return new Ready(release.version(), plan);
	}

	/** Le jeu se ferme : lance le petit programme qui remplacera le jar juste après. Selon la version du jeu, appelé deux fois. */
	public static void stop() {
		Ready now = ready;
		ready = null;
		if (now == null || now.version != null && !Settings.updateAlone()) return;
		// Les mods d'un ami changent aussi à la fermeture : chacun son tour.
		if (ModJournal.last(FriendMods.folder()).state() == State.WAITING) return;
		try {
			now.plan.runQuietlyAfterGame(RunningServer.java(), folder());
		} catch (ServerException e) {
			Sharing.LOGGER.warn("Mise à jour : le programme d'installation n'a pas démarré ({})", e.reason());
		}
	}

	private static String version() {
		return ready == null ? null : ready.version;
	}

	/** Le réglage, dans le menu Portcraft. */
	static void button(ColumnScreen screen) {
		boolean alone = Settings.updateAlone();
		Button button = screen.button(Text.UPDATES.get((alone ? Text.YES : Text.NO).get().getString()), () -> {
			Settings.updateAlone(!alone);
			if (!alone && !OFF && ready == null && looking == null) look();
			screen.rebuild();
		});
		Component help = Text.UPDATES_HELP.get();
		button.setTooltip(Tooltip.create(alone && version() != null ? Text.literal(Text.UPDATE_READY.get(ready.version).getString() + "\n").append(help) : help));
	}

	private static Path folder() {
		return Sharing.directory().resolve("maj");
	}
}
