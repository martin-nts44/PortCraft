package portcraft.client;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import portcraft.core.Doorman;
import portcraft.core.Guest;
import portcraft.core.HostSession;
import portcraft.roles.Known;
import portcraft.roles.Visitors;
import portcraft.server.RunningServer;
import portcraft.server.SavedServer;
import portcraft.server.ServerProperties;
import portcraft.server.Setup;

/** Un serveur du joueur. C'est un autre programme : Portcraft n'y agit que sur la liaison de chaque ami. */
final class SharedServer implements Place {
	private final SavedServer server;
	/** {@code null} s'il ne s'agit que de consulter les joueurs d'un serveur qui n'est pas partagé. */
	private final RunningServer running;
	private final String host;
	private final Visitors visitors;
	private HostSession session;
	private volatile List<Integer> accepted = List.of();

	/**
	 * Pour partager ce serveur. Lit son dossier : à appeler hors du fil du jeu.
	 *
	 * @param host pseudo de l'hôte
	 */
	SharedServer(RunningServer running, String host) {
		this(running.server(), running, host);
		// Choisi et enregistré dès maintenant s'il manque : ensuite, il est déjà en mémoire.
		visitors.world();
	}

	/** Pour en consulter les joueurs. Lit son dossier : à appeler hors du fil du jeu. */
	SharedServer(SavedServer server) {
		this(server, null, null);
	}

	private SharedServer(SavedServer server, RunningServer running, String host) {
		this.server = server;
		this.running = running;
		this.host = host;
		this.visitors = new Visitors(server.directory());
	}

	boolean is(SavedServer other) {
		return server.id().equals(other.id());
	}

	/** Vrai si ce serveur laisse chacun choisir son pseudo sans vérifier son compte. À appeler hors du fil du jeu. */
	static boolean offline(Path directory) {
		try {
			String value = ServerProperties.load(directory).get("online-mode");
			// Comme le jeu : tout ce qui n'est pas « true » vaut non, mais une clé absente vaut oui.
			return value != null && !Boolean.parseBoolean(value);
		} catch (IOException e) {
			return false;
		}
	}

	@Override
	public boolean server() {
		return true;
	}

	/**
	 * L'invitation annonce la version de ce jeu, et l'ami n'entre que si la sienne la comprend. Un serveur qui accepte d'autres
	 * versions se joue donc normalement, mais ne peut pas être annoncé correctement.
	 */
	@Override
	public Component prepare() {
		if (!ready()) return Text.SERVER_NOT_READY.get();
		String version = server.gameVersion();
		if (version == null || Setup.canJoin(Sharing.gameVersion(), version)) return null;
		Sharing.LOGGER.warn("Partage : le serveur n'a pas la même version de Minecraft que le jeu");
		return Text.SERVER_OTHER_VERSION.get(Text.safe(version), Sharing.gameVersion());
	}

	private boolean ready() {
		return running != null && running == LocalServers.running() && running.phase() == RunningServer.Phase.READY;
	}

	@Override
	public int port() {
		return running.port();
	}

	@Override
	public String world() {
		return visitors.world();
	}

	@Override
	public Doorman doorman() {
		return visitors.doorman(host);
	}

	@Override
	public byte[] card() {
		LocalGame.Card card = LocalGame.server(host, running);
		accepted = card.accepted();
		return card.bytes();
	}

	@Override
	public List<Integer> accepted() {
		return accepted;
	}

	@Override
	public void shared(HostSession session) {
		this.session = session;
	}

	@Override
	public void unshared() {
		session = null;
	}

	@Override
	public boolean there(Minecraft minecraft) {
		return ready();
	}

	/** Personne d'autre que l'hôte ne l'arrête : {@link #there} suffit. */
	@Override
	public boolean reachable() {
		return true;
	}

	/** Le serveur continue de tourner : l'hôte peut y jouer seul. */
	@Override
	public void close() {
	}

	/** L'hôte peut être en jeu, ici ou ailleurs, ou attendre sur l'écran titre. L'écran d'invitation, lui, montre déjà tout. */
	@Override
	public void tell(Minecraft minecraft, Component message, Component brief) {
		if (minecraft.player != null) Chat.show(minecraft, message);
		else if (!InviteScreen.isOpen()) Toasts.show(minecraft, Text.PORTCRAFT.get(), brief);
	}

	@Override
	public int friends() {
		return session == null ? 0 : session.friends().size();
	}

	private Set<String> online() {
		return session == null ? Set.of() : session.friends().stream().map(Guest::id).collect(Collectors.toSet());
	}

	@Override
	public List<Guest> requests() {
		return visitors.requests();
	}

	@Override
	public void accept(Guest guest) {
		visitors.accept(guest);
	}

	@Override
	public void refuse(Guest guest) {
		visitors.refuse(guest);
	}

	@Override
	public List<Known> known() {
		return visitors.known(online()::contains);
	}

	@Override
	public void setRole(String id, String roleId) {
		// Les droits se règlent sur le serveur lui-même.
	}

	@Override
	public void kick(String id) {
		cut(id, "L'hôte t'a expulsé de ce serveur. / The host removed you from this server.");
	}

	@Override
	public void ban(String id) {
		// Dans cet ordre : une fois coupé, il doit déjà trouver la porte fermée.
		visitors.ban(id, true);
		cut(id, "L'hôte t'a banni de ce serveur. / The host banned you from this server.");
	}

	/** Le serveur dit d'abord pourquoi, dans les deux langues : couper seulement la liaison n'afficherait que « Déconnecté ». */
	private void cut(String id, String reason) {
		HostSession sharing = session;
		if (sharing == null) return;
		if (!playing(sharing, id)) {
			// Il attend, ou regarde encore ses mods : sans cela, il entrerait ensuite.
			sharing.disconnect(id);
			return;
		}
		for (Guest guest : sharing.friends()) {
			// Un vrai pseudo, et rien d'autre : « @a » viserait tout le monde.
			if (guest.id().equals(id) && guest.name().matches("\\w{1,16}")) running.send("kick " + guest.name() + " " + reason);
		}
		cutLater(sharing, id, 30);
	}

	/** Un serveur chargé met du temps à répondre : trois secondes au plus. Quoi qu'il en fasse, la liaison est coupée ensuite. */
	private static void cutLater(HostSession sharing, String id, int tries) {
		CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS).execute(() -> {
			if (tries > 0 && playing(sharing, id)) cutLater(sharing, id, tries - 1);
			else sharing.disconnect(id);
		});
	}

	private static boolean playing(HostSession sharing, String id) {
		return sharing.friends().stream().anyMatch(guest -> guest.id().equals(id));
	}

	@Override
	public void unban(String id) {
		visitors.ban(id, false);
	}

	@Override
	public void forget(String id) {
		if (!online().contains(id)) visitors.forget(id);
	}

	@Override
	public Object version() {
		return List.of(visitors.version(), online());
	}
}
