package portcraft.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** Ce que le serveur intégré range autrement selon les versions, ici pour Minecraft 1.21 à 1.21.8. */
public final class WorldAccess {
	/** Vrai si les combats entre joueurs sont une règle du jeu, gardée dans le monde. */
	public static final boolean PVP_IS_A_RULE = false;

	private WorldAccess() {
	}

	/** Le jeu les autorise à nouveau à chaque chargement du monde. */
	static void allowPvp(MinecraftServer server, boolean allowed) {
		server.setPvpAllowed(allowed);
	}

	/** Le point d'apparition, ou {@code null} s'il n'est pas dans cette dimension. */
	static BlockPos spawn(ServerLevel level) {
		return level.dimension() == Level.OVERWORLD ? level.getSharedSpawnPos() : null;
	}
}
