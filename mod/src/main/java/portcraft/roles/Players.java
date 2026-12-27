package portcraft.roles;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

import com.mojang.authlib.GameProfile;
import io.netty.channel.local.LocalAddress;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import portcraft.core.Doorman;
import portcraft.core.Guest;
import portcraft.mixin.roles.PlayerAccessor;
import portcraft.world.FriendLimits;

/**
 * Les joueurs du monde ouvert : qui est venu, avec quel rôle, et qui attend une réponse.
 * Utilisable depuis n'importe quel fil ; ce qui touche au jeu est transmis à celui du serveur.
 */
public final class Players {
	private static final String FILE = "portcraft.json";
	private static final String WITHOUT_GUEST = "uuid:";

	private static volatile Players current;
	/** Retrouve l'ami derrière un port local ; {@code null} quand rien n'est partagé. */
	private static volatile IntFunction<Guest> guests;
	/** Vrai quand Portcraft a ouvert le monde lui-même : personne n'a alors de raison d'arriver par un autre chemin. */
	private static volatile boolean exclusive;

	private final IntegratedServer server;
	private final PlayerBook book;
	/** Les joueurs présents, sauf l'hôte : lui n'a jamais de rôle, donc jamais de limite. */
	private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
	/** Vrai dès que le portier est en service, même si {@link #guests} n'est pas encore branché : dans le doute, les rôles s'appliquent. */
	private volatile boolean sharing;

	private static final class Session {
		final String id;
		long lastNotice = Long.MIN_VALUE;

		Session(String id) {
			this.id = id;
		}
	}

	private Players(IntegratedServer server) {
		this.server = server;
		this.book = new PlayerBook(server.getWorldPath(LevelResource.ROOT).resolve(FILE), Settings.book());
	}

	/** Les joueurs de ce monde. La même instance tant que le monde est ouvert. */
	public static synchronized Players of(IntegratedServer server) {
		Players players = current;
		if (players == null || players.server != server) current = players = new Players(server);
		return players;
	}

	/**
	 * À appeler avec {@code session::guestAt} quand le partage démarre, et avec {@code null} quand il s'arrête.
	 * {@code openedByUs} : le monde n'était pas déjà ouvert au réseau local, donc seuls nos invités peuvent entrer.
	 * Sans partage, une partie ouverte au réseau local par le bouton du jeu garde le comportement du jeu.
	 */
	public static void guests(IntFunction<Guest> source, boolean openedByUs) {
		guests = source;
		exclusive = openedByUs;
		Players players = current;
		if (source == null && players != null) players.sharing = false;
	}

	private static Guest guestBehind(SocketAddress address) {
		IntFunction<Guest> source = guests;
		return source != null && address instanceof InetSocketAddress remote ? source.apply(remote.getPort()) : null;
	}

	// ---- Pour les écrans ----

	/** Tous ceux qui sont déjà entrés dans ce monde, hôte non compris. */
	public List<Known> known() {
		return book.known(this::online);
	}

	/** Ceux qui attendent que l'hôte les laisse entrer, du plus ancien au plus récent. */
	public List<Guest> requests() {
		return book.requests();
	}

	/** Laisse entrer, cette fois et les suivantes. */
	public void accept(Guest guest) {
		book.accept(guest);
	}

	/** Refuse pour cette fois : la personne pourra redemander. */
	public void refuse(Guest guest) {
		book.refuse(guest);
	}

	public void setRole(String id, String roleId) {
		if (book.setRole(id, roleId)) refresh(id);
	}

	/** Déconnecte sans interdire de revenir. */
	public void kick(String id) {
		disconnect(Set.of(id), Notice.KICKED);
	}

	/** Déconnecte et interdit de revenir, sous quelque pseudo que ce soit. */
	public void ban(String id) {
		book.setBanned(id, true);
		disconnect(Set.of(id), Notice.BANNED);
	}

	/**
	 * Le partage s'arrête : renvoie tous les amis en leur disant pourquoi, et donne leurs identifiants. Ceux du réseau local, entrés sans
	 * Portcraft, restent.
	 */
	public Set<String> dismiss() {
		Set<String> friends = sessions.values().stream().map(session -> session.id).filter(id -> !id.startsWith(WITHOUT_GUEST)).collect(Collectors.toSet());
		if (!friends.isEmpty()) disconnect(friends, Notice.STOPPED);
		return friends;
	}

	public void unban(String id) {
		book.setBanned(id, false);
	}

	/** Oublie un joueur absent : il sera traité comme un nouveau. Sans effet s'il est en jeu. */
	public void forget(String id) {
		if (!online(id)) book.forget(id);
	}

	/** Change à chaque modification : un écran sait ainsi quand se redessiner. */
	public int version() {
		return book.version();
	}

	/** L'identifiant de ce monde, à donner au partage. Voir {@link portcraft.core.Invite#world()}. */
	public String world() {
		return book.world();
	}

	/** Décide qui entre. À donner au partage. */
	public Doorman doorman() {
		sharing = true;
		return book;
	}

	// ---- Appelé par le jeu, sur le fil du serveur ----

	/** Raison de refuser cette connexion, ou {@code null}. */
	public static Component refusal(MinecraftServer server, SocketAddress address, UUID uuid, String name) {
		// L'hôte est le seul relié à l'intérieur même du jeu.
		if (!(server instanceof IntegratedServer world) || address instanceof LocalAddress || !of(world).sharing) return null;
		Guest guest = guestBehind(address);
		// Un autre mod a pu ouvrir son propre accès au monde : l'hôte n'y verrait passer aucune demande.
		if (guest == null && exclusive) return Notice.ONLY_PORTCRAFT.inBoth();
		if (guest != null && !guest.name().equals(name)) return Notice.WRONG_NAME.inBoth();
		if (of(world).book.banned(idOf(guest, uuid))) return Notice.BANNED.inBoth();
		return FriendLimits.full(world, uuid) ? Component.translatable("multiplayer.disconnect.server_full") : null;
	}

	/** Vrai si ce monde est partagé : {@link #refusal} compte alors les joueurs, avec la limite choisie par l'hôte. */
	public static boolean countsPlayers(MinecraftServer server) {
		Players players = current;
		return players != null && players.server == server && players.sharing;
	}

	/** Vrai si l'hôte a laissé entrer ce visiteur par Portcraft. */
	public static boolean invited(SocketAddress address) {
		return guestBehind(address) != null;
	}

	/** Vrai si le monde en cours est partagé et n'a été ouvert que par nous : {@link #refusal} n'y laisse alors entrer que nos invités. */
	public static boolean onlyGuests() {
		Players players = current;
		return players != null && players.sharing && exclusive;
	}

	/**
	 * Un lanceur hors ligne range le skin de l'hôte sur ce PC : ses amis ne peuvent pas l'ouvrir, mais ils en recevraient l'adresse, avec le
	 * chemin du fichier. Elle n'est donc plus transmise. L'hôte garde ce skin dans son propre jeu, qui l'a déjà reçu.
	 * Sur le fil du serveur.
	 */
	public static void hideLocalSkin(MinecraftServer server, UUID host) {
		ServerPlayer player = server.getPlayerList().getPlayer(host);
		if (player == null || !Profiles.onlyHere(player.getGameProfile())) return;
		((PlayerAccessor) player).portcraft$setGameProfile(new GameProfile(player.getUUID(), player.getScoreboardName()));
	}

	/** Avant l'entrée en jeu : à partir d'ici, le rôle s'applique. */
	public static void arriving(MinecraftServer server, Connection connection, ServerPlayer player) {
		if (connection.isMemoryConnection() || !(server instanceof IntegratedServer world)) return;
		Players players = of(world);
		if (!players.sharing) return;
		String id = idOf(guestBehind(connection.getRemoteAddress()), player.getUUID());
		players.sessions.put(player.getUUID(), new Session(id));
		players.book.arrived(id, player.getScoreboardName());
	}

	public static void entered(ServerPlayer player) {
		Players players = current;
		if (players != null) players.applyMode(player);
	}

	public static void left(ServerPlayer player) {
		Players players = current;
		if (players != null && players.sessions.remove(player.getUUID()) != null) players.book.changed();
	}

	/** Vrai pour un joueur présent qui n'est pas l'hôte, tant que le monde est partagé. */
	public static boolean isGuest(UUID uuid) {
		return roleOf(uuid) != null;
	}

	/** Le rôle d'un joueur présent, ou {@code null} pour l'hôte et pour toute partie qui n'est pas la nôtre. */
	public static Role roleOf(UUID uuid) {
		Players players = current;
		if (players == null) return null;
		Session session = players.sessions.get(uuid);
		return session == null ? null : players.book.role(session.id);
	}

	/** Vrai au plus une fois toutes les deux secondes, pour ne pas inonder un joueur de messages. */
	static boolean mayNotify(ServerPlayer player) {
		Players players = current;
		Session session = players == null ? null : players.sessions.get(player.getUUID());
		long now = System.nanoTime();
		if (session == null || session.lastNotice != Long.MIN_VALUE && now - session.lastNotice < 2_000_000_000L) return false;
		session.lastNotice = now;
		return true;
	}

	/** Un rôle a été modifié ou supprimé : ceux qui l'ont sont peut-être en jeu. */
	static void rolesChanged() {
		Players players = current;
		if (players == null) return;
		players.book.changed();
		players.refresh(null);
	}

	/** Le mode de jeu du monde a changé : les amis dont le rôle n'en impose pas un autre le prennent aussitôt. Sur le fil du serveur. */
	public static void worldModeChanged() {
		Players players = current;
		if (players == null) return;
		for (ServerPlayer player : List.copyOf(players.server.getPlayerList().getPlayers())) {
			Session session = players.sessions.get(player.getUUID());
			if (session == null || players.book.role(session.id).mode() != Mode.WORLD || players.deadForGood(player)) continue;
			player.setGameMode(players.worldMode());
		}
	}

	/** Clé d'un joueur : celle, infalsifiable, de son installation, ou à défaut son compte. */
	private static String idOf(Guest guest, UUID uuid) {
		return guest != null ? guest.id() : WITHOUT_GUEST + uuid;
	}

	private boolean online(String id) {
		for (Session session : sessions.values()) if (session.id.equals(id)) return true;
		return false;
	}

	/** Applique à nouveau le rôle des joueurs concernés, ou de tous si {@code id} est nul. */
	private void refresh(String id) {
		if (sessions.isEmpty()) return;
		server.execute(() -> {
			for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
				Session session = sessions.get(player.getUUID());
				if (session == null || id != null && !session.id.equals(id)) continue;
				// Un coffre resté ouvert échapperait au nouveau rôle.
				if (player.containerMenu != player.inventoryMenu) player.closeContainer();
				applyMode(player);
				server.getPlayerList().sendPlayerPermissionLevel(player);
			}
		});
	}

	private void applyMode(ServerPlayer player) {
		Session session = sessions.get(player.getUUID());
		if (session == null) return;
		Mode mode = book.role(session.id).mode();
		GameType wanted = switch (mode) {
			case SURVIVAL -> GameType.SURVIVAL;
			case CREATIVE -> GameType.CREATIVE;
			case ADVENTURE -> GameType.ADVENTURE;
			case SPECTATOR -> GameType.SPECTATOR;
			// Rien à défaire si aucun rôle n'avait imposé de mode : une commande /gamemode reste valable.
			case WORLD -> book.modeImposed(session.id) ? worldMode() : null;
		};
		if (wanted != null && !deadForGood(player)) player.setGameMode(wanted);
		book.modeImposed(session.id, mode != Mode.WORLD);
	}

	/** En extrême, un mort est spectateur : changer de mode ne doit pas le ressusciter. */
	private boolean deadForGood(ServerPlayer player) {
		return server.getWorldData().isHardcore() && player.isSpectator();
	}

	private GameType worldMode() {
		GameType forced = server.getForcedGameType();
		return forced != null ? forced : server.getDefaultGameType();
	}

	private void disconnect(Set<String> ids, Notice reason) {
		server.execute(() -> {
			for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
				Session session = sessions.get(player.getUUID());
				if (session != null && ids.contains(session.id)) player.connection.disconnect(reason.to(player));
			}
		});
	}
}
