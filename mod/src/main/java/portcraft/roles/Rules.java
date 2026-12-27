package portcraft.roles;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.ArmorStandItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.EndCrystalItem;
import net.minecraft.world.item.FireChargeItem;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.HangingEntityItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.ThrowablePotionItem;
import net.minecraft.world.item.WindChargeItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Ce que le monde de l'hôte refuse à un joueur selon son rôle. Interrogé par les mixins, toujours côté serveur :
 * un ami qui modifierait son jeu n'y gagnerait rien.
 */
public final class Rules {
	private static final double REACH = 16;

	private Rules() {
	}

	public static boolean allows(ServerPlayer player, Permission permission) {
		Role role = Players.roleOf(player.getUUID());
		return role == null || role.allows(permission);
	}

	/** Rend au client l'état réel de son inventaire, que son jeu a pu modifier d'avance, et lui dit pourquoi. */
	public static void refuse(ServerPlayer player, Permission permission) {
		player.containerMenu.sendAllDataToRemote();
		if (Players.mayNotify(player)) player.sendSystemMessage(Notice.refusing(permission).to(player), true);
	}

	/** Comme {@link #refuse}, pour un endroit que l'hôte protège. Voir {@link portcraft.world.FriendLimits#protects}. */
	public static void refuseNearSpawn(ServerPlayer player) {
		player.containerMenu.sendAllDataToRemote();
		if (Players.mayNotify(player)) player.sendSystemMessage(Notice.NEAR_SPAWN.to(player), true);
	}

	// ---- Blocs ----

	/** Casser. Un coffre cassé répand son contenu : il faut aussi avoir le droit de l'ouvrir. */
	public static boolean mayBreak(ServerPlayer player, BlockPos pos) {
		if (Players.roleOf(player.getUUID()) == null) return true;
		// Trop loin, le jeu refuse de lui-même ; regarder ce bloc pourrait charger une région du monde.
		if (!pos.closerToCenterThan(player.position(), REACH)) return true;
		Permission missing = !allows(player, Permission.BUILD) ? Permission.BUILD
				: !allows(player, Permission.CONTAINERS) && storesItems(level(player), pos) ? Permission.CONTAINERS : null;
		if (missing == null) return true;
		resend(player, pos);
		refuse(player, missing);
		return false;
	}

	/** Suite donnée à un clic droit sur un bloc. */
	public enum Click {
		/** Le jeu suit son cours. */
		NORMAL,
		/** Le bloc lui-même ne réagit pas, mais l'objet en main peut servir, comme en étant accroupi. */
		ITEM_ONLY,
		REFUSED
	}

	public static Click click(ServerPlayer player, ItemStack stack, BlockPos pos) {
		if (Players.roleOf(player.getUUID()) == null) return Click.NORMAL;
		boolean storage = storesItems(level(player), pos);
		Permission needed = storage ? Permission.CONTAINERS : Permission.USE;
		if (allows(player, needed)) return Click.NORMAL;
		// En spectateur, le jeu ne laisse déjà rien faire d'autre que regarder dans les coffres.
		if (player.isSpectator()) return storage ? Click.REFUSED : Click.NORMAL;
		boolean handsFull = (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty()) && !Modded.reachBlockWhenSneaking(player, pos);
		if (handsFull) {
			// Accroupi avec un objet en main, le jeu ignore déjà le bloc.
			if (player.isSecondaryUseActive()) return Click.NORMAL;
			// Poser un bloc contre un mur reste possible, mais pas contre une porte qu'on voulait ouvrir.
			if (!storage && !stack.isEmpty() && !moves(level(player).getBlockState(pos))) return Click.ITEM_ONLY;
		}
		return Click.REFUSED;
	}

	/** Prévient et rétablit une porte ou un coffre que le jeu de l'ami a peut-être déjà ouvert. */
	public static void refuseClick(ServerPlayer player, BlockPos pos) {
		resend(player, pos);
		refuse(player, storesItems(level(player), pos) ? Permission.CONTAINERS : Permission.USE);
	}

	/** Se servir d'un objet contre un bloc : poser, labourer, allumer, faire pousser... */
	public static boolean mayUseOnBlock(ServerPlayer player, ItemStack stack) {
		if (allows(player, Permission.BUILD)) return true;
		// Manger en regardant le sol passe aussi par ici : pas de reproche dans ce cas.
		if (builds(stack)) refuse(player, Permission.BUILD);
		return false;
	}

	/** Se servir d'un objet sans viser de bloc. Seuls comptent ceux qui changent le monde ou visent quelqu'un. */
	public static boolean mayUseInAir(ServerPlayer player, ItemStack stack) {
		if (Players.roleOf(player.getUUID()) == null) return true;
		Item item = stack.getItem();
		if (item instanceof BucketItem || item instanceof BoatItem || item instanceof SpawnEggItem) return check(player, Permission.BUILD);
		if (item instanceof WindChargeItem) return check(player, Permission.USE);
		if (item instanceof ThrowablePotionItem) {
			return allows(player, Permission.HIT_MOBS) || check(player, Permission.HIT_PLAYERS);
		}
		// Le nénuphar se pose ainsi ; pour les autres blocs, ce clic ne fait rien.
		return !(item instanceof BlockItem) || stack.has(DataComponents.FOOD) || allows(player, Permission.BUILD);
	}

	private static boolean check(ServerPlayer player, Permission permission) {
		if (allows(player, permission)) return true;
		refuse(player, permission);
		return false;
	}

	private static boolean builds(ItemStack stack) {
		Item item = stack.getItem();
		if (item instanceof BlockItem) return !stack.has(DataComponents.FOOD);
		return item instanceof BucketItem || item instanceof BoatItem || item instanceof SpawnEggItem || item instanceof MinecartItem
				|| item instanceof HangingEntityItem || item instanceof ArmorStandItem || item instanceof EndCrystalItem
				|| item instanceof FlintAndSteelItem || item instanceof FireChargeItem || item instanceof BoneMealItem
				|| stack.is(ItemTags.AXES) || stack.is(ItemTags.SHOVELS) || stack.is(ItemTags.HOES);
	}

	private static boolean storesItems(Level level, BlockPos pos) {
		BlockEntity block = level.getBlockEntity(pos);
		// Le coffre de l'Ender n'en fait pas partie : chacun n'y voit que ses propres objets.
		return block instanceof Container || block instanceof MenuProvider || block != null && Modded.holdsItems(level, pos, block);
	}

	private static boolean moves(BlockState state) {
		return state.hasProperty(BlockStateProperties.OPEN) || state.hasProperty(BlockStateProperties.POWERED);
	}

	/** Renvoie le bloc visé et ceux du dessus et du dessous, pour les portes. */
	private static void resend(ServerPlayer player, BlockPos pos) {
		Level level = level(player);
		for (BlockPos each : new BlockPos[] {pos, pos.above(), pos.below()}) {
			player.connection.send(new ClientboundBlockUpdatePacket(level, each));
		}
	}

	// ---- Créatures et objets posés ----

	/** Clic droit sur une entité. */
	public static boolean mayTouch(ServerPlayer player, Entity target) {
		if (Players.roleOf(player.getUUID()) == null) return true;
		return check(player, target instanceof Container || Modded.holdsItems(target) ? Permission.CONTAINERS
				: target instanceof ArmorStand || target instanceof BlockAttachedEntity ? Permission.BUILD : Permission.USE);
	}

	/** Coup direct. */
	public static boolean mayHit(ServerPlayer player, Entity target) {
		Permission missing = missingToHurt(player, target);
		if (missing == null) return true;
		refuse(player, missing);
		return false;
	}

	/** Dégâts, d'où qu'ils viennent : flèche, potion, balayage, explosion... */
	public static boolean shields(Entity victim, DamageSource source) {
		return source.getEntity() instanceof ServerPlayer attacker && attacker != victim && missingToHurt(attacker, victim) != null;
	}

	private static Permission missingToHurt(ServerPlayer player, Entity target) {
		if (Players.roleOf(player.getUUID()) == null) return null;
		if (target instanceof Player) return missing(player, Permission.HIT_PLAYERS);
		if (target instanceof Interaction) return missing(player, Permission.USE);
		if (target instanceof ArmorStand || target instanceof BlockAttachedEntity || target instanceof EndCrystal || target instanceof VehicleEntity) {
			Permission missing = missing(player, Permission.BUILD);
			// Un wagonnet-coffre détruit répand son contenu.
			return missing == null && target instanceof Container ? missing(player, Permission.CONTAINERS) : missing;
		}
		return missing(player, Permission.HIT_MOBS);
	}

	private static Permission missing(ServerPlayer player, Permission permission) {
		return allows(player, permission) ? null : permission;
	}

	/** Inventaire d'une monture, d'un véhicule ou d'un bloc, ouvert sans clic droit. Le sac qu'un joueur porte sur lui n'est pas concerné. */
	public static boolean mayOpen(ServerPlayer player, Object provider) {
		boolean storage = provider instanceof Container || provider instanceof BlockEntity
				|| provider instanceof Entity entity && Modded.holdsItems(entity);
		return !storage || check(player, Permission.CONTAINERS);
	}

	public static boolean mayOpenMount(ServerPlayer player) {
		return check(player, Permission.CONTAINERS);
	}

	/** Champ piétiné, œufs de tortue écrasés. Sans message : ce n'est pas un geste volontaire. */
	public static boolean mayTrample(Entity entity) {
		return !(entity instanceof ServerPlayer player) || allows(player, Permission.BUILD);
	}

	/** Passe par {@link Entity} : le type renvoyé par la version propre aux joueurs change selon les versions du jeu. */
	private static Level level(Entity player) {
		return player.level();
	}
}
