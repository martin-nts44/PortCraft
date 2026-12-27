package portcraft.client;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import portcraft.Platform;
import portcraft.mods.ModJournal;
import portcraft.mods.ModJournal.State;
import portcraft.mods.Rejoin;
import portcraft.mods.WaitingFiles;
import portcraft.server.ServerException;

/**
 * Les mods changés pour rejoindre un ami, d'un lancement du jeu à l'autre : dit au joueur ce qui a été fait, et lui permet de tout
 * remettre. Tout se passe sur le fil principal du jeu, sauf mention contraire.
 */
public final class FriendMods {
	/**
	 * Où en sont ses mods.
	 *
	 * @param rejoin l'invitation gardée avant de fermer le jeu, ou {@code null}
	 * @param reverted les mods que le lanceur a remis de lui-même
	 */
	record Status(ModJournal journal, Rejoin rejoin, List<String> reverted) {
	}

	private static CompletableFuture<Status> reading;
	/** {@code null} tant que le disque n'a pas été lu. */
	private static Status status;
	/** Vrai si un résultat reste à montrer. */
	private static boolean news;
	/** Vrai une fois que le jeu a fini de démarrer. */
	private static boolean ready;

	private FriendMods() {
	}

	/** Au lancement du jeu. Rend la main aussitôt. */
	static void start() {
		ModJournal.gameStarted(folder());
		read();
		LocalServers.later(() -> {
			WaitingFiles.cleanUp(folder());
			return null;
		});
	}

	static void read() {
		reading = LocalServers.later(() -> {
			ModJournal journal = ModJournal.last(folder());
			List<String> reverted = List.of();
			try {
				if (journal.state() == State.DONE && journal.isNew()) reverted = journal.undoneByLauncher();
			} catch (ServerException e) {
				// Le reste compte plus : le joueur doit pouvoir remettre ses mods.
				Sharing.LOGGER.warn("Mods : le dossier ne se lit pas ({})", e.reason());
			}
			return new Status(journal, Rejoin.read(folder()), reverted);
		});
	}

	/** Appelé à chaque tick du jeu : montre une fois, sur l'écran titre, ce qu'est devenu le dernier changement. */
	public static void tick(Minecraft minecraft) {
		// Un lanceur peut ouvrir un monde ou un serveur sans passer par l'écran titre.
		if (!ready && (minecraft.level != null || Screens.current(minecraft) instanceof TitleScreen)) {
			ready = true;
			LocalServers.later(() -> {
				ModJournal.gameReady(folder());
				return null;
			});
		}
		if (reading != null && reading.isDone()) {
			try {
				status = reading.join();
				news = status.journal.isNew();
				if (news) Sharing.LOGGER.info("Mods : dernier changement {} ({})", status.journal.state(), status.journal.cause());
			} catch (CompletionException e) {
				Sharing.LOGGER.warn("Mods : l'état des changements ne se lit pas ({})", e.getCause().getClass().getSimpleName());
			}
			reading = null;
		}
		if (status != null && status.rejoin != null && status.rejoin.expired()) forgetInvite();
		if (!news || !(Screens.current(minecraft) instanceof TitleScreen title)) return;
		news = false;
		Status shown = status;
		// Sans effet sur un changement coupé : il revient à chaque lancement, tant qu'il n'est pas fini.
		LocalServers.later(() -> {
			shown.journal.seen();
			return null;
		});
		// Un changement remplacé par un autre n'a plus rien à dire.
		if (shown.journal.cause() != ModJournal.Cause.REPLACED) Screens.open(minecraft, new ModResultScreen(title, shown));
	}

	/** Le changement coupé en plein travail, que le joueur doit finir avant tout autre, ou {@code null}. Voir {@link ModResultScreen}. */
	static Status unfinished() {
		return status != null && status.journal.state() == State.HALF_DONE ? status : null;
	}

	/** Les mods changés en ce moment pour un ami, ou {@code null} s'ils sont comme le joueur les a mis. */
	static ModJournal changed() {
		return status != null && status.journal.isOpen() ? status.journal : null;
	}

	/** L'invitation gardée avant de relancer le jeu, ou {@code null}. */
	static Rejoin kept() {
		return status == null ? null : status.rejoin;
	}

	/** Elle a servi, ou ne vaut plus. */
	static void forgetInvite() {
		status = new Status(status.journal, null, status.reverted);
		LocalServers.later(() -> {
			Rejoin.forget(folder());
			return null;
		});
	}

	/** Pour qui ils sont changés, ou « ton ami ». */
	static String changedFor() {
		return ModText.friend(String.join(", ", status.journal.friends()));
	}

	// ---- Installation ----

	/** Le dossier de Portcraft pour tout ce qui touche aux mods d'un ami. */
	static Path folder() {
		return Sharing.directory().resolve("mods-ami");
	}

	/** Ce qui est là sans être dans le dossier des mods, et dont un mod peut exiger une version. */
	static Map<String, String> provided() {
		return Map.of("minecraft", Platform.gameVersion(), "java", String.valueOf(Runtime.version().feature()), Platform.loader().equals("fabric") ? "fabricloader" : Platform.loader(),
				Platform.loaderVersion());
	}
}
