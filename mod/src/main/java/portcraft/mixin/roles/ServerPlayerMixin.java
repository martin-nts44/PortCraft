package portcraft.mixin.roles;

import java.util.OptionalInt;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Permission;
import portcraft.roles.Rules;

@Mixin(ServerPlayer.class)
abstract class ServerPlayerMixin {
	/** Bateau-coffre ouvert avec la touche d'inventaire, conteneur ouvert par un autre mod... */
	@Inject(method = "openMenu", at = @At("HEAD"), cancellable = true)
	private void portcraft$openMenu(MenuProvider provider, CallbackInfoReturnable<OptionalInt> info) {
		if (!Rules.mayOpen((ServerPlayer) (Object) this, provider)) info.setReturnValue(OptionalInt.empty());
	}

	@Inject(method = "openHorseInventory", at = @At("HEAD"), cancellable = true)
	private void portcraft$openHorse(CallbackInfo info) {
		if (!Rules.mayOpenMount((ServerPlayer) (Object) this)) info.cancel();
	}

	/** Consulté pour les projectiles du joueur : flèche enflammée sur un feu de camp ou de la TNT, pot brisé à distance... */
	@Inject(method = "mayInteract", at = @At("HEAD"), cancellable = true)
	private void portcraft$projectileOnBlock(CallbackInfoReturnable<Boolean> info) {
		if (!Rules.allows((ServerPlayer) (Object) this, Permission.BUILD)) info.setReturnValue(false);
	}
}
