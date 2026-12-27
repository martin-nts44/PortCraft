package portcraft.mixin.roles;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.players.NameAndId;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Permission;
import portcraft.roles.Players;
import portcraft.roles.Role;

/**
 * Droit aux commandes, pour Minecraft 1.21.11 à 26.2. Niveau « maître du jeu » au plus : au-delà, un ami pourrait
 * expulser des joueurs ou ouvrir le monde au réseau. La liste des opérateurs du jeu n'est jamais modifiée.
 */
@Mixin(MinecraftServer.class)
abstract class RightsMixin {
	@Inject(method = "getProfilePermissions", at = @At("HEAD"), cancellable = true)
	private void portcraft$rights(NameAndId profile, CallbackInfoReturnable<LevelBasedPermissionSet> info) {
		Role role = Players.roleOf(profile.id());
		if (role != null) info.setReturnValue(role.allows(Permission.COMMANDS) ? LevelBasedPermissionSet.GAMEMASTER : LevelBasedPermissionSet.ALL);
	}
}
