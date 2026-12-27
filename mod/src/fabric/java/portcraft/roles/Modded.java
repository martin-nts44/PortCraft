package portcraft.roles;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Ce que les règles des rôles doivent savoir des objets et blocs ajoutés par d'autres mods. Fabric n'a rien de commun à ce sujet. */
final class Modded {
	private Modded() {
	}

	static boolean holdsItems(Level level, BlockPos pos, BlockEntity block) {
		return false;
	}

	static boolean holdsItems(Entity entity) {
		return false;
	}

	/** Vrai si ces objets en main laissent un joueur accroupi se servir quand même du bloc. */
	static boolean reachBlockWhenSneaking(Entity player, BlockPos pos) {
		return false;
	}
}
