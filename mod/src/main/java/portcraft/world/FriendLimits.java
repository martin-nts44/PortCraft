package portcraft.world;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import portcraft.roles.Permission;
import portcraft.roles.Players;
import portcraft.roles.Rules;
import portcraft.world.WorldOptions.Values;

/** Ce que les réglages du monde changent pour les amis. L'hôte n'est jamais concerné, ni une partie qui n'est pas partagée. */
public final class FriendLimits {
	private static final int TICKS_BETWEEN_CHECKS = 20;
	private static final long MINUTE = 60_000_000_000L;

	private static final Map<UUID, Watch> WATCHED = new ConcurrentHashMap<>();
	/** Ne sert qu'au fil du jeu. */
	private static int ticks;

	/** Un ami présent. Ne sert qu'au fil du serveur. */
	private static final class Watch {
		long lastAction;
		Vec3 position;
		float yaw;
		float pitch;
		long stillSince;
		int hostView;
		int view;

		/** Vrai si ce joueur a fait quelque chose depuis la dernière fois. Avant 1.21.2, le jeu ne compte pas les déplacements comme une action. */
		boolean moved(ServerPlayer player) {
			boolean moved = player.getLastActionTime() != lastAction || !player.position().equals(position)
					|| player.getYRot() != yaw || player.getXRot() != pitch;
			lastAction = player.getLastActionTime();
			position = player.position();
			yaw = player.getYRot();
			pitch = player.getXRot();
			return moved;
		}
	}

	private FriendLimits() {
	}

	/** Un joueur vient d'entrer. Pour l'hôte, c'est que le monde vient de se charger. Sur le fil du serveur. */
	public static void entered(MinecraftServer server, ServerPlayer player) {
		if (!(server instanceof IntegratedServer world)) return;
		WorldOptions options = WorldOptions.of(world);
		options.apply();
		if (!Players.isGuest(player.getUUID())) return;
		WATCHED.remove(player.getUUID());
		String welcome = options.values().welcome();
		if (!welcome.isEmpty()) player.sendSystemMessage(Component.literal(welcome), false);
	}

	/**
	 * Vrai s'il n'y a plus de place pour ce joueur. S'il figure déjà parmi les présents, c'est qu'il revient après une coupure
	 * que le serveur n'a pas encore remarquée : il ne se prend pas sa propre place.
	 */
	public static boolean full(MinecraftServer server, UUID arriving) {
		return server.getPlayerList().getPlayers().stream().filter(player -> !player.getUUID().equals(arriving)).count() >= WorldOptions.now().players();
	}

	/** Jusqu'où le monde est envoyé à ce joueur, en chunks. */
	public static int view(ServerPlayer player, int distance) {
		int most = WorldOptions.now().viewDistance();
		return most == 0 || most >= distance || !Players.isGuest(player.getUUID()) ? distance : most;
	}

	/** Vrai si cet ami ne doit rien toucher ici, trop près du point d'apparition. Ceux qui ont droit aux commandes en sont dispensés. */
	public static boolean protects(ServerLevel level, BlockPos pos, ServerPlayer player) {
		int radius = WorldOptions.now().spawnProtection();
		if (radius == 0 || !Players.isGuest(player.getUUID()) || Rules.allows(player, Permission.COMMANDS)) return false;
		BlockPos spawn = WorldAccess.spawn(level);
		if (spawn == null || Math.max(Math.abs(pos.getX() - spawn.getX()), Math.abs(pos.getZ() - spawn.getZ())) > radius) return false;
		Rules.refuseNearSpawn(player);
		return true;
	}

	/** Appelé à chaque tick du jeu, avec {@code null} hors d'un monde solo. */
	public static void tick(IntegratedServer server) {
		if (server == null || !server.isPublished() || ++ticks % TICKS_BETWEEN_CHECKS != 0) return;
		server.execute(() -> check(server));
	}

	private static void check(IntegratedServer server) {
		Values values = WorldOptions.of(server).values();
		int hostView = server.getPlayerList().getViewDistance();
		int view = values.viewDistance() == 0 ? hostView : Math.min(hostView, values.viewDistance());
		long now = System.nanoTime();
		Set<UUID> present = new HashSet<>();
		for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
			if (!Players.isGuest(player.getUUID())) continue;
			present.add(player.getUUID());
			Watch watch = WATCHED.computeIfAbsent(player.getUUID(), id -> {
				Watch fresh = new Watch();
				fresh.stillSince = now;
				// À l'entrée et à chaque changement, le jeu annonce à tous la distance de l'hôte.
				fresh.hostView = fresh.view = hostView;
				return fresh;
			});
			if (watch.view != view || watch.hostView != hostView) {
				// Sans cela, l'ami verrait le bord du monde envoyé au lieu du brouillard habituel.
				player.connection.send(new ClientboundSetChunkCacheRadiusPacket(view));
				watch.view = view;
				watch.hostView = hostView;
			}
			if (watch.moved(player)) {
				watch.stillSince = now;
			} else if (values.idleMinutes() > 0 && now - watch.stillSince > values.idleMinutes() * MINUTE) {
				player.connection.disconnect(Component.translatable("multiplayer.disconnect.idling"));
			}
		}
		WATCHED.keySet().retainAll(present);
	}
}
