package portcraft.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelData;

/** Ce que le serveur intégré range autrement selon les versions, ici pour Minecraft 1.21.9 et suivantes. */
public final class WorldAccess {
	/** Vrai si les combats entre joueurs sont une règle du jeu, gardée dans le monde. */
	public static final boolean PVP_IS_A_RULE = true;

	private WorldAccess() {
	}

	/** Sans effet : la règle du jeu suffit. */
	static void allowPvp(MinecraftServer server, boolean allowed) {
	}

	/** Le point d'apparition, ou {@code null} s'il n'est pas dans cette dimension. */
	static BlockPos spawn(ServerLevel level) {
		LevelData.RespawnData spawn = level.getRespawnData();
		return level.dimension() == spawn.dimension() ? spawn.pos() : null;
	}
}
