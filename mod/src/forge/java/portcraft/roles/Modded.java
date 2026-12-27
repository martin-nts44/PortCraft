package portcraft.roles;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;

/** Ce que les règles des rôles doivent savoir des objets et blocs ajoutés par d'autres mods. */
final class Modded {
	private Modded() {
	}

	/** Tuyaux, sacs à dos posés, etc. : ils ne sont pas des coffres pour Minecraft, mais Forge sait qu'ils contiennent des objets. */
	static boolean holdsItems(Level level, BlockPos pos, BlockEntity block) {
		if (block.getCapability(ForgeCapabilities.ITEM_HANDLER).isPresent()) return true;
		for (Direction side : Direction.values()) {
			if (block.getCapability(ForgeCapabilities.ITEM_HANDLER, side).isPresent()) return true;
		}
		return false;
	}

	/** Véhicules avec une soute. Pas les êtres vivants : pour Forge, tout joueur « contient » son inventaire. */
	static boolean holdsItems(Entity entity) {
		return !(entity instanceof LivingEntity) && entity.getCapability(ForgeCapabilities.ITEM_HANDLER).isPresent();
	}

	/** Vrai si ces objets en main laissent un joueur accroupi se servir quand même du bloc. */
	static boolean reachBlockWhenSneaking(Entity entity, BlockPos pos) {
		return entity instanceof Player player && player.getMainHandItem().doesSneakBypassUse(player.level(), pos, player)
				&& player.getOffhandItem().doesSneakBypassUse(player.level(), pos, player);
	}
}
