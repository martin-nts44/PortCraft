package portcraft.client;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.HttpUtil;
import portcraft.core.Doorman;
import portcraft.core.Guest;
import portcraft.core.HostSession;
import portcraft.roles.Known;
import portcraft.roles.Players;

/** Le monde solo en cours, ouvert sur ce PC le temps du partage. */
final class SoloWorld implements Place {
	private static final int MAX_EMPTYING_TICKS = 200;
	/** Un port libre pour Minecraft peut être pris pour un autre mod, qui fait alors échouer l'ouverture. */
	private static final int OPENING_ATTEMPTS = 3;

	/** Monde dont le partage est fini, mais que les derniers amis n'ont pas encore quitté. */
	private static IntegratedServer emptying;
	private static int emptyingTicks;

	private final IntegratedServer server;
	private final String host;
	private volatile List<Integer> accepted = List.of();
	/** Vrai si c'est nous, et non le bouton « Ouvrir au LAN », qui avons ouvert le monde. */
	private boolean openedByUs;

	SoloWorld(IntegratedServer server) {
		this.server = server;
		// Relevé ici, sur le fil du jeu : la fiche se prépare sur un autre.
		this.host = Minecraft.getInstance().getUser().getName();
	}

	private Players players() {
		return Players.of(server);
	}

	@Override
	public boolean server() {
		return false;
	}

	@Override
	public Component prepare() {
		if (emptying == server) {
			// Relancé aussitôt après un arrêt : le monde est encore ouvert, et c'est toujours nous qui l'avons ouvert.
			emptying = null;
			openedByUs = true;
		}
		if (server.isPublished()) return null;
		if (!open()) {
			Sharing.LOGGER.warn("Partage : Minecraft n'a pas pu ouvrir le monde");
			return Text.WORLD_NOT_OPENED.get();
		}
		openedByUs = true;
		return null;
	}

	private boolean open() {
		for (int i = 0; i < OPENING_ATTEMPTS; i++) {
			if (((LocalWorld) server).portcraft$open(HttpUtil.getAvailablePort())) return true;
		}
		return false;
	}

	@Override
	public int port() {
		return server.getPort();
	}

	@Override
	public String world() {
		return players().world();
	}

	@Override
	public Doorman doorman() {
		return players().doorman();
	}

	@Override
	public byte[] card() {
		LocalGame.Card card = LocalGame.world(host, port());
		accepted = card.accepted();
		return card.bytes();
	}

	@Override
	public List<Integer> accepted() {
		return accepted;
	}

	@Override
	public void shared(HostSession session) {
		Players.guests(session::guestAt, openedByUs);
		UUID host = Minecraft.getInstance().getUser().getProfileId();
		server.execute(() -> Players.hideLocalSkin(server, host));
	}

	@Override
	public Set<String> dismiss() {
		return players().dismiss();
	}

	@Override
	public void unshared() {
		Players.guests(null, false);
	}

	@Override
	public boolean there(Minecraft minecraft) {
		return minecraft.getSingleplayerServer() == server;
	}

	@Override
	public boolean reachable() {
		return server.isPublished();
	}

	/**
	 * Le monde ne redevient solo qu'une fois vide. Sinon le menu ouvert le mettrait aussitôt en pause,
	 * et Minecraft ne remarquerait le départ des amis qu'à la reprise du jeu.
	 */
	@Override
	public void close() {
		if (openedByUs) {
			emptying = server;
			emptyingTicks = 0;
		}
		openedByUs = false;
	}

	/** Appelé à chaque tick : referme le monde après le départ des derniers amis. */
	static void finishEmptying(Minecraft minecraft) {
		if (emptying == null) return;
		if (minecraft.getSingleplayerServer() != emptying) {
			emptying = null;
		} else if (emptying.getPlayerCount() <= 1 || ++emptyingTicks > MAX_EMPTYING_TICKS) {
			((LocalWorld) emptying).portcraft$close();
			emptying = null;
		}
	}

	@Override
	public void tell(Minecraft minecraft, Component message, Component brief) {
		if (minecraft.player == null) return;
		UUID host = minecraft.player.getUUID();
		server.execute(() -> {
			ServerPlayer player = server.getPlayerList().getPlayer(host);
			if (player != null) player.sendSystemMessage(message, false);
		});
	}

	@Override
	public int friends() {
		return Math.max(0, server.getPlayerCount() - 1);
	}

	@Override
	public List<Guest> requests() {
		return players().requests();
	}

	@Override
	public void accept(Guest guest) {
		players().accept(guest);
	}

	@Override
	public void refuse(Guest guest) {
		players().refuse(guest);
	}

	@Override
	public List<Known> known() {
		return players().known();
	}

	@Override
	public void setRole(String id, String roleId) {
		players().setRole(id, roleId);
	}

	@Override
	public void kick(String id) {
		players().kick(id);
	}

	@Override
	public void ban(String id) {
		players().ban(id);
	}

	@Override
	public void unban(String id) {
		players().unban(id);
	}

	@Override
	public void forget(String id) {
		players().forget(id);
	}

	@Override
	public Object version() {
		return players().version();
	}
}
