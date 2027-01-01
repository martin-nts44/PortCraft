package portcraft.client;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import portcraft.Platform;
import portcraft.core.Guest;
import portcraft.core.HostSession;
import portcraft.core.HostSession.Phase;
import portcraft.core.Invite;
import portcraft.core.Offer;
import portcraft.server.RunningServer;
import portcraft.server.SavedServer;

/** Le partage en cours, s'il y en a un : celui du monde solo, ou celui d'un serveur. Tout se passe sur le fil principal du jeu. */
public final class Sharing {
	/** Le journal ne reçoit jamais le code, le lien, le nom du tunnel ni une adresse IP. */
	static final Logger LOGGER = LoggerFactory.getLogger("Portcraft");

	private static HostSession session;
	/** Ce qui est partagé. {@code null} quand rien ne l'est, ou si l'ouverture a échoué. */
	private static Place place;
	/** Le serveur à partager, pendant que son dossier est lu hors du fil du jeu. */
	private static CompletableFuture<Place> loading;
	/** Vrai si le dernier partage, réussi ou non, est celui d'un serveur. */
	private static boolean ofServer;
	private static boolean opening;
	/** Le joueur a choisi « Héberger » : le prochain monde chargé sera ouvert à ses amis. */
	private static boolean nextWorld;
	private static Phase seen;
	private static long seenSince;
	private static Component problem;
	private static int ticks;
	/** Demandes d'entrée déjà annoncées à l'hôte. */
	private static final Set<String> announced = new HashSet<>();

	private Sharing() {
	}

	/** Partage le monde solo en cours. Sans effet si un partage est déjà actif. */
	static void start(Minecraft minecraft) {
		if (active()) return;
		IntegratedServer world = minecraft.getSingleplayerServer();
		if (world != null) share(new SoloWorld(world));
	}

	/** Partage le serveur lancé par Portcraft, que l'hôte y joue ou non. Sans effet si un partage est déjà actif. */
	static void startServer(Minecraft minecraft) {
		if (active()) return;
		RunningServer running = LocalServers.running();
		String host = minecraft.getUser().getName();
		forget();
		ofServer = true;
		if (running == null) problem = Text.SERVER_NOT_READY.get();
		else loading = LocalServers.later(() -> new SharedServer(running, host));
	}

	private static void share(Place chosen) {
		forget();
		ofServer = chosen.server();
		opening = true;
		try {
			problem = chosen.prepare();
		} finally {
			opening = false;
		}
		if (problem != null) return;
		place = chosen;
		session = HostSession.start(directory(), place.port(), place.server(), SharedConstants.getProtocolVersion(), gameVersion(),
				place.world(), chosen::card, place.doorman(), new Offer(Platform.modJar(), Platform.loader()));
		place.shared(session);
		Pings.follow(session);
		seen = session.phase();
		seenSince = System.nanoTime();
		LOGGER.info("Partage : démarrage");
	}

	/** Vrai pendant que nous ouvrons le monde : les mods qui en profitent pour le publier ailleurs doivent s'abstenir. */
	public static boolean opening() {
		return opening;
	}

	static void stop() {
		if (session != null) {
			session.stop(place == null ? Set.of() : place.dismiss());
			LOGGER.info("Partage : arrêté par l'hôte");
		}
		if (place != null) place.close();
		forget();
	}

	/** Appelé à chaque tick du jeu : suit l'avancement et arrête tout quand le monde se ferme ou que le serveur s'arrête. */
	public static void tick(Minecraft minecraft) {
		OtherMods.follow(minecraft);
		SoloWorld.finishEmptying(minecraft);
		if (nextWorld) startNextWorld(minecraft);
		if (loading != null && loading.isDone()) share(loading.join());
		if (session == null) return;
		if (!place.there(minecraft)) {
			session.stop();
			LOGGER.info("Partage : arrêté avec {}", ofServer ? "le serveur" : "le monde");
			forget();
			return;
		}
		// Après un échec, c'est nous qui avons refermé : la vraie raison doit rester à l'écran.
		if (seen != Phase.FAILED && !place.reachable()) {
			// Refermé par un autre mod. Le menu de l'Aether, par exemple, garde le monde chargé derrière l'écran titre.
			session.stop();
			LOGGER.info("Partage : arrêté, un autre mod a refermé le monde");
			Screen current = Screens.current(minecraft);
			if (current == null || current instanceof PauseScreen) {
				tellFailure(minecraft, Text.WORLD_CLOSED.get());
			}
			forget();
			return;
		}
		announceRequests(minecraft);
		// Un serveur tourne dans son propre programme : son Distant Horizons n'est pas le nôtre.
		if (!ofServer && ++ticks % 20 == 0) {
			IntegratedServer world = minecraft.getSingleplayerServer();
			OtherMods.share(session.friends().size(), session.waitingMillis(), world == null ? 0 : world.getAverageTickTimeNanos());
		}
		Phase now = session.phase();
		if (now == seen) return;
		LOGGER.info("Partage : {} terminé en {} s, maintenant {}", seen, seconds(seenSince), now);
		seen = now;
		seenSince = System.nanoTime();
		if (now == Phase.READY) {
			if (InviteScreen.isOpen()) InviteScreen.copyLink();
			else place.tell(minecraft, (ofServer ? Text.CHAT_SERVER_READY : Text.CHAT_READY).get().withStyle(ChatFormatting.GREEN), Text.SERVER_READY.get());
		} else if (now == Phase.FAILED) {
			problem = Text.of(session.failure().reason()).get();
			LOGGER.warn("Partage : échec {} ({})", session.failure().reason(), causes(session.failure()));
			if (!InviteScreen.isOpen()) tellFailure(minecraft, problem);
			place.close();
			// L'échec reste affiché, mais plus personne n'entre par nous : l'hôte peut ouvrir son monde au réseau local.
			place.unshared();
		}
	}

	private static void tellFailure(Minecraft minecraft, Component reason) {
		place.tell(minecraft, Text.CHAT_FAILED.get(reason.getString()).withStyle(ChatFormatting.RED), Text.SHARING_STOPPED.get());
	}

	// ---- Héberger depuis l'écran titre ----

	/** Le prochain monde chargé sera ouvert aux amis. */
	static void shareNextWorld() {
		nextWorld = true;
	}

	/** Le joueur est revenu en arrière sans choisir de monde. */
	public static void forgetNextWorld() {
		nextWorld = false;
	}

	public static boolean sharesNextWorld() {
		return nextWorld;
	}

	private static void startNextWorld(Minecraft minecraft) {
		if (minecraft.getSingleplayerServer() == null || minecraft.player == null) return;
		// Tant qu'un écran de chargement est affiché, le monde n'est pas prêt.
		Screen current = Screens.current(minecraft);
		if (current != null && !(current instanceof PauseScreen)) return;
		nextWorld = false;
		start(minecraft);
		Screens.open(minecraft, new InviteScreen(null));
	}

	// ---- État, pour les écrans ----

	/** {@code null} quand rien n'est partagé. */
	static Phase phase() {
		// La lecture du dossier d'un serveur dure un instant : elle se montre comme l'étape qui suit.
		if (loading != null) return Phase.DOWNLOADING;
		return session == null ? null : seen;
	}

	static boolean active() {
		return loading != null || session != null && seen != Phase.FAILED;
	}

	public static boolean ready() {
		return session != null && seen == Phase.READY;
	}

	/** Vrai si le partage en cours, ou le dernier essai, est celui d'un serveur et non d'un monde solo. */
	static boolean ofServer() {
		return ofServer;
	}

	/** Le serveur partagé, ou {@code null} si rien ne l'est ou si c'est un monde solo. */
	static Place sharedServer() {
		return ofServer ? place : null;
	}

	/** Ce serveur, pour en consulter les joueurs. S'il est partagé, c'est bien le partage en cours qui est renvoyé, et tout de suite. */
	static CompletableFuture<Place> placeOf(SavedServer server) {
		if (place instanceof SharedServer shared && shared.is(server)) return CompletableFuture.completedFuture(shared);
		if (loading != null && LocalServers.runOf(server) != null) return loading;
		return LocalServers.later(() -> new SharedServer(server));
	}

	static int downloadPercent() {
		return session == null ? 0 : (int) (session.progress() * 100);
	}

	/** Depuis quand dure la phase en cours. */
	static long phaseSeconds() {
		return (System.nanoTime() - seenSince) / 1_000_000_000L;
	}

	static int friends() {
		return place == null ? 0 : place.friends();
	}

	/** Voir {@link Place#accepted}. */
	static List<Integer> accepted() {
		return place == null ? List.of() : place.accepted();
	}

	/** Les amis qui attendent l'accord de l'hôte. */
	static List<Guest> requests() {
		return ready() ? place.requests() : List.of();
	}

	/** Pourquoi le dernier partage a échoué, ou {@code null}. */
	static Component problem() {
		return problem;
	}

	static void copyLink(Minecraft minecraft) {
		Invite invite = session == null ? null : session.invite();
		if (invite != null) minecraft.keyboardHandler.setClipboard(invite.link());
	}

	static void copyCode(Minecraft minecraft) {
		Invite invite = session == null ? null : session.invite();
		if (invite != null) minecraft.keyboardHandler.setClipboard(invite.encode());
	}

	// ---- Installation ----

	/** Dossier de l'outil de connexion et de la clé de ce joueur. */
	static Path directory() {
		return Platform.gameDirectory().resolve("portcraft");
	}

	static String gameVersion() {
		return Platform.gameVersion();
	}

	// ---- Détails ----

	private static void forget() {
		if (place != null) place.unshared();
		Pings.follow(null);
		OtherMods.share(0, 0, 0);
		session = null;
		place = null;
		loading = null;
		ofServer = false;
		seen = null;
		problem = null;
		announced.clear();
	}

	private static void announceRequests(Minecraft minecraft) {
		List<Guest> requests = requests();
		if (requests.isEmpty()) {
			announced.clear();
			return;
		}
		announced.removeIf(id -> requests.stream().noneMatch(guest -> guest.id().equals(id)));
		for (Guest guest : requests) {
			if (!announced.add(guest.id())) continue;
			LOGGER.info("Partage : un joueur demande à entrer");
			String name = Text.safe(guest.name());
			place.tell(minecraft, Text.CHAT_REQUEST.get(name).withStyle(ChatFormatting.YELLOW), Text.WANTS_IN.get(name));
			Sounds.knock(minecraft);
		}
	}

	static String seconds(long since) {
		return String.format(Locale.ROOT, "%.1f", (System.nanoTime() - since) / 1e9);
	}

	/** Le message, puis la cause profonde : c'est elle qui explique un échec inattendu. */
	private static String causes(Throwable problem) {
		StringBuilder text = new StringBuilder(withoutAddresses(problem.getMessage()));
		Throwable cause = problem.getCause();
		for (int depth = 0; cause != null && depth < 5; depth++, cause = cause.getCause()) text.append(" <- ").append(withoutAddresses(cause.toString()));
		return text.toString();
	}

	/** Un message d'erreur de l'outil de connexion peut citer le tunnel ou une adresse : on les retire. */
	static String withoutAddresses(String message) {
		String clean = hideAddresses(message);
		return clean.length() > 300 ? clean.substring(0, 300) : clean;
	}

	/** Pareil, sans rien couper : la console d'un serveur se lit en entier. */
	static String hideAddresses(String message) {
		if (message == null) return "";
		return message.replaceAll("[A-Za-z0-9-]+\\.trycloudflare\\.com\\S*", "<tunnel>")
				.replaceAll("\\d{1,3}(?:\\.\\d{1,3}){3}", "<ip>")
				.replaceAll("(?i)\\b[0-9a-f]{0,4}(?::[0-9a-f]{0,4}){3,}", "<ip>");
	}
}
