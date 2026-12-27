package portcraft.mixin.roles;

import java.util.OptionalInt;
import java.util.function.Consumer;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Rules;

/** Les mods NeoForge ouvrent leurs conteneurs par cette seconde méthode, que Minecraft n'a pas. */
@Mixin(ServerPlayer.class)
abstract class ModdedMenuMixin {
	@Inject(method = "openMenu(Lnet/minecraft/world/MenuProvider;Ljava/util/function/Consumer;)Ljava/util/OptionalInt;",
			at = @At("HEAD"), cancellable = true)
	private void portcraft$openModdedMenu(MenuProvider provider, Consumer<RegistryFriendlyByteBuf> data, CallbackInfoReturnable<OptionalInt> info) {
		if (!Rules.mayOpen((ServerPlayer) (Object) this, provider)) info.setReturnValue(OptionalInt.empty());
	}
}
