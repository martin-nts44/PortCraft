package portcraft.client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import portcraft.Platform;
import portcraft.server.Found;
import portcraft.server.HostRights;
import portcraft.server.Inspector;
import portcraft.server.Memory;
import portcraft.server.RunningServer;
import portcraft.server.RunningServer.Phase;
import portcraft.server.SavedServer;
import portcraft.server.ServerBook;
import portcraft.server.ServerException;
import portcraft.server.Web;

/**
 * Les serveurs du joueur, vus par les écrans. Un seul tourne à la fois : c'est déjà beaucoup de mémoire à côté du jeu.
 * Tout se passe sur le fil principal du jeu.
 */
public final class LocalServers {
	/** Une page web où joindre l'auteur, que PaperMC demande dans chaque requête. Vide tant qu'il n'en a pas choisi une. */
	private static final String CONTACT = "";

	static {
		Web.agent("portcraft/" + Platform.modVersion() + (CONTACT.isEmpty() ? "" : " (" + CONTACT + ")"));
	}

	private static ServerBook book;
	/** La liste se lit au lancement, quand le jeu ne sait encore rien afficher : le joueur est prévenu sur l'écran titre. */
	private static boolean damageToTell;
	private static RunningServer running;
	/** La dernière phase remarquée, et depuis quand elle dure. */
	private static Phase seen;
	private static long seenSince;
	/** L'adresse du serveur en marche, telle que le jeu la voit quand l'hôte y est connecté. */
	private static ServerData joined;

	private LocalServers() {
	}

	static ServerBook book() {
		if (book != null) return book;
		book = new ServerBook(Sharing.directory().resolve("servers.json"));
		if (book.damaged() != null) {
			Sharing.LOGGER.warn("Serveurs : liste illisible, gardée dans {}", book.damaged().getFileName());
			damageToTell = true;
		}
		return book;
	}

	/** Où sont rangés les serveurs que Portcraft installe. */
	static Path folder() {
		return Sharing.directory().resolve("servers");
	}

	/** Un petit travail à faire hors du fil du jeu. */
	static <T> CompletableFuture<T> later(Supplier<T> work) {
		return CompletableFuture.supplyAsync(work, task -> Thread.ofPlatform().daemon().name("portcraft-serveurs").start(task));
	}

	// ---- La liste ----

	/** Ajoute un serveur que le joueur vient de montrer. S'il est déjà dans la liste, met sa fiche à jour. */
	static SavedServer add(Minecraft minecraft, Found found) {
		Path directory = found.directory().toAbsolutePath().normalize();
		String name = directory.getFileName() == null ? found.brand() : directory.getFileName().toString();
		boolean created = directory.startsWith(folder().toAbsolutePath().normalize());
		try {
			book().add(name, found, Memory.now().suggested(found.kind()), created);
		} catch (IOException e) {
			notSaved(minecraft, e);
		}
		return book().in(directory);
	}

	/** Change la fiche telle qu'elle est maintenant : sa version a pu être apprise pendant que le joueur choisissait. */
	static void change(Minecraft minecraft, SavedServer server, UnaryOperator<SavedServer> change) {
		SavedServer now = book().get(server.id());
		if (now == null) return;
		try {
			book().save(change.apply(now));
		} catch (IOException e) {
			notSaved(minecraft, e);
		}
	}

	/** Retire de la liste, sans toucher au dossier du serveur. */
	static void remove(Minecraft minecraft, SavedServer server) {
		try {
			book().remove(server.id());
		} catch (IOException e) {
			notSaved(minecraft, e);
		}
	}

	/** Le changement vaut quand même jusqu'à la fermeture du jeu. */
	private static void notSaved(Minecraft minecraft, IOException problem) {
		Sharing.LOGGER.warn("Serveurs : liste non enregistrée", problem);
		Toasts.show(minecraft, Text.PORTCRAFT.get(), ServerText.LIST_NOT_SAVED.get());
	}

	// ---- Le serveur en marche ----

	/** Le dernier serveur lancé, même arrêté ou en échec. {@code null} si aucun ne l'a été depuis l'ouverture du jeu. */
	static RunningServer running() {
		return running;
	}

	/** La partie en cours de ce serveur, ou {@code null} s'il n'est pas le dernier lancé. */
	static RunningServer runOf(SavedServer server) {
		return running != null && running.server().id().equals(server.id()) ? running : null;
	}

	/** Vrai si un serveur tourne, démarre ou finit d'enregistrer : aucun autre ne peut alors être lancé. */
	static boolean busy() {
		return running != null && running.alive();
	}

	/** Depuis quand le serveur démarre, tourne ou s'arrête. */
	static long phaseSeconds() {
		// La phase vient de changer, et le tick qui le remarque n'est pas encore passé.
		if (running == null || running.phase() != seen) return 0;
		return (System.nanoTime() - seenSince) / 1_000_000_000L;
	}

	static void start(SavedServer server) {
		if (busy()) return;
		joined = null;
		running = RunningServer.start(server, RunningServer.java(), Sharing.directory());
		seen = Phase.STARTING;
		seenSince = System.nanoTime();
		Sharing.LOGGER.info("Serveurs : démarrage de {} ({} Mo)", server.brand(), server.memoryMb());
	}

	/** Demande l'arrêt : le monde est d'abord enregistré. Sans effet si c'est déjà demandé. N'attend jamais. */
	public static void stop() {
		if (!busy() || running.phase() == Phase.STOPPING) return;
		running.stop();
		Sharing.LOGGER.info("Serveurs : arrêt demandé");
	}

	/** Fait entrer l'hôte dans son serveur, depuis l'écran titre. Quitter une autre partie revient au joueur. */
	static void join(Minecraft minecraft, Screen from) {
		if (running == null || running.phase() != Phase.READY || minecraft.level != null) return;
		String address = running.address();
		if (address.contains(":")) address = "[" + address + "]";
		joined = new ServerData(running.server().name(), address + ":" + running.port(), ServerData.Type.OTHER);
		ConnectScreen.startConnecting(from, minecraft, ServerAddress.parseString(joined.ip), joined, false, null);
	}

	/** Vrai si l'hôte joue en ce moment sur son serveur. */
	public static boolean playing(Minecraft minecraft) {
		return busy() && inside(minecraft);
	}

	/** Reconnaît aussi le serveur quand le joueur y est entré par le menu Multijoueur. */
	private static boolean inside(Minecraft minecraft) {
		if (running == null || minecraft.level == null || minecraft.getConnection() == null) return false;
		if (joined != null && minecraft.getCurrentServer() == joined) return true;
		return minecraft.getConnection().getConnection().getRemoteAddress() instanceof InetSocketAddress to
				&& to.getPort() == running.port() && to.getAddress() != null && to.getAddress().isLoopbackAddress();
	}

	/** Combien d'amis un arrêt couperait, pour ce que ce jeu en sait. */
	static int friends(Minecraft minecraft) {
		int invited = Sharing.ofServer() ? Sharing.friends() : 0;
		return playing(minecraft) ? Math.max(invited, minecraft.getConnection().getOnlinePlayers().size() - 1) : invited;
	}

	/** Appelé à chaque tick du jeu : remarque les changements d'état du serveur et prévient le joueur. */
	public static void tick(Minecraft minecraft) {
		if (damageToTell && Screens.current(minecraft) instanceof TitleScreen) {
			damageToTell = false;
			Toasts.show(minecraft, Text.PORTCRAFT.get(), ServerText.LIST_DAMAGED.get());
		}
		if (running == null || running.phase() == seen) return;
		Phase now = running.phase();
		Sharing.LOGGER.info("Serveurs : {} pendant {} s, maintenant {}", seen, Sharing.seconds(seenSince), now);
		seen = now;
		seenSince = System.nanoTime();
		switch (now) {
			case READY -> {
				firstTime(minecraft, running);
				// Rien à dire à celui qui est déjà en train d'y entrer.
				if (joined == null) tell(minecraft, ServerText.TOLD_READY, ChatFormatting.GREEN);
			}
			case STOPPED -> tell(minecraft, running.saved() ? ServerText.TOLD_SAVED : ServerText.TOLD_STOPPED, ChatFormatting.GRAY);
			case FAILED -> {
				// Le détail vient de la console : il se montre au joueur, mais ne va pas dans le journal.
				Sharing.LOGGER.warn("Serveurs : échec {}", running.failure().reason());
				tell(minecraft, ServerText.TOLD_FAILED, ChatFormatting.RED);
			}
			default -> { }
		}
	}

	private static void tell(Minecraft minecraft, ServerText news, ChatFormatting color) {
		Screen screen = Screens.current(minecraft);
		// Ces écrans montrent déjà l'état du serveur.
		if (screen instanceof StartScreen || screen instanceof ServersScreen || screen instanceof ServerScreen || screen instanceof ConsoleScreen
				|| screen instanceof AddonsScreen) return;
		SavedServer known = book().get(running.server().id());
		String name = (known == null ? running.server() : known).name();
		// Sur son propre serveur, le chat disparaît avec lui.
		if (minecraft.player != null && !inside(minecraft)) Chat.show(minecraft, ServerText.TOLD.get(name, news.get().getString()).withStyle(color));
		else Toasts.show(minecraft, Text.literal(name), news.get());
	}

	// ---- Les droits de l'hôte ----

	/** Le serveur est prêt : fait ce qui ne se fait qu'une fois. */
	private static void firstTime(Minecraft minecraft, RunningServer run) {
		String name = minecraft.getUser().getName();
		UUID account = minecraft.getUser().getProfileId();
		ServerBook list = book();
		later(() -> {
			// Un serveur que le joueur avait déjà garde ses réglages : il a un bouton pour demander les droits lui-même.
			if (run.server().created() && HostRights.accepts(name)) {
				try {
					send(run, HostRights.missing(run.server(), account, name));
				} catch (IOException e) {
					Sharing.LOGGER.warn("Serveurs : droits de l'hôte non donnés", e);
				}
			}
			learnVersion(list, run.server());
			return null;
		});
	}

	/** Donne à l'hôte tous les droits sur le serveur en marche, à sa demande. */
	static void giveAllRights(Minecraft minecraft) {
		RunningServer run = running;
		String name = minecraft.getUser().getName();
		UUID account = minecraft.getUser().getProfileId();
		later(() -> {
			try {
				send(run, HostRights.all(run.server(), account, name));
			} catch (IOException e) {
				Sharing.LOGGER.warn("Serveurs : droits de l'hôte non donnés", e);
			}
			return null;
		});
	}

	private static void send(RunningServer run, List<String> commands) {
		commands.forEach(run::send);
	}

	/** Certains serveurs ne disent leur version de Minecraft qu'après un premier lancement. Hors du fil du jeu. */
	private static void learnVersion(ServerBook list, SavedServer server) {
		if (server.gameVersion() != null) return;
		List<String> program = server.launch().program();
		Path jar = program.size() > 1 && program.get(0).equals("-jar") ? server.directory().resolve(program.get(1)) : server.directory();
		try {
			String version = Inspector.inspect(Files.exists(jar) ? jar : server.directory()).gameVersion();
			SavedServer now = list.get(server.id());
			if (version == null || now == null) return;
			list.save(now.with(new Found(now.directory(), now.launch(), now.kind(), now.brand(), version)));
		} catch (ServerException e) {
			Sharing.LOGGER.info("Serveurs : version toujours inconnue ({})", e.reason());
		} catch (IOException e) {
			Sharing.LOGGER.warn("Serveurs : liste non enregistrée", e);
		}
	}
}
