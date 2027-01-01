package portcraft.client;

import java.net.InetSocketAddress;
import java.util.EnumSet;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action;
import net.minecraft.server.players.PlayerList;
import portcraft.core.EdgePing;
import portcraft.core.Guest;
import portcraft.core.HostSession;

/**
 * Les ms de la liste des joueurs (touche Tab). Le jeu n'en mesure que toutes les 15 secondes et ne les annonce que toutes les 30 : un ami
 * restait donc longtemps à 0. Et l'hôte, dont le jeu est le serveur, y restait toujours. La liaison de Portcraft, elle, se mesure chaque seconde.
 *
 * <p>Pour un ami, c'est l'aller-retour entier jusqu'à l'hôte. Pour l'hôte, ou quelqu'un qui joue seul, celui entre son PC et Cloudflare.
 */
public final class Pings {
	private static final int SECOND = 20;
	/** Entre deux mesures de l'hôte vers Cloudflare, en ms : quand il regarde la liste, et quand seuls ses amis peuvent la regarder. */
	private static final long WATCHED = 1_000;
	private static final long SHARED = 5_000;

	private static volatile HostSession session;
	private static int ticks;
	/** Les amis présents sur le serveur de l'hôte, un autre programme qui ne connaît pas ces mesures. Ne sert qu'au fil du jeu. */
	private static final Map<PlayerInfo, Integer> ON_SERVER = new WeakHashMap<>();

	private Pings() {
	}

	/** Le partage en cours, ou {@code null}. */
	static void follow(HostSession sharing) {
		session = sharing;
	}

	/** Appelé à chaque tick du jeu. Ne fait rien tant qu'aucun ami n'est là. */
	public static void tick(Minecraft minecraft) {
		if (++ticks % SECOND != 0) return;
		ON_SERVER.clear();
		HostSession sharing = session;
		if (sharing == null || sharing.friends().isEmpty()) return;
		if (LocalServers.playing(minecraft)) {
			ClientPacketListener game = minecraft.getConnection();
			for (Guest guest : sharing.friends()) {
				PlayerInfo player = game.getPlayerInfo(guest.name());
				int trip = sharing.tripMillis(guest);
				if (player != null && trip >= 0) ON_SERVER.put(player, trip);
			}
			return;
		}
		IntegratedServer world = minecraft.getSingleplayerServer();
		if (world == null) return;
		EdgePing.CLOUDFLARE.refresh(SHARED);
		world.execute(() -> {
			PlayerList players = world.getPlayerList();
			players.broadcastAll(new ClientboundPlayerInfoUpdatePacket(EnumSet.of(Action.UPDATE_LATENCY), players.getPlayers()));
		});
	}

	/**
	 * Ce que le monde de l'hôte annonce à tous pour ce joueur. Sur le fil du serveur.
	 *
	 * @param measured ce que le jeu a mesuré lui-même
	 */
	public static int announced(Connection connection, int measured) {
		int trip = -1;
		if (connection.isMemoryConnection()) {
			trip = EdgePing.CLOUDFLARE.millis();
		} else {
			HostSession sharing = session;
			if (sharing != null && connection.getRemoteAddress() instanceof InetSocketAddress from) {
				Guest guest = sharing.guestAt(from.getPort());
				if (guest != null) trip = sharing.tripMillis(guest);
			}
		}
		return trip < 0 ? measured : trip;
	}

	/** Ce que la liste montre pour ce joueur, ou -1 si on ne le sait pas encore. Appelé à chaque image tant que la touche est enfoncée. */
	public static int shown(PlayerInfo player) {
		Minecraft minecraft = Minecraft.getInstance();
		ClientPacketListener game = minecraft.getConnection();
		if (game == null || minecraft.player == null) return player.getLatency();
		if (game.getPlayerInfo(minecraft.player.getUUID()) != player) return ON_SERVER.getOrDefault(player, player.getLatency());
		// Le serveur est sur ce PC : le chemin jusqu'à lui ne dit rien.
		if (minecraft.hasSingleplayerServer() || LocalServers.playing(minecraft)) {
			EdgePing.CLOUDFLARE.refresh(WATCHED);
			return EdgePing.CLOUDFLARE.millis();
		}
		int trip = JoinScreen.tripMillis(minecraft);
		return trip < 0 ? player.getLatency() : trip;
	}
}
