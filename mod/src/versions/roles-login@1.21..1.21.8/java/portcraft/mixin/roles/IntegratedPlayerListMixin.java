package portcraft.mixin.roles;

import java.net.SocketAddress;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.server.IntegratedPlayerList;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Players;

/** Contrôle à l'entrée, pour Minecraft 1.21 à 1.21.8. */
@Mixin(IntegratedPlayerList.class)
abstract class IntegratedPlayerListMixin {
	@Inject(method = "canPlayerLogin", at = @At("HEAD"), cancellable = true)
	private void portcraft$check(SocketAddress address, GameProfile profile, CallbackInfoReturnable<Component> info) {
		Component refusal = Players.refusal(((PlayerList) (Object) this).getServer(), address, profile.getId(), profile.getName());
		if (refusal != null) info.setReturnValue(refusal);
	}
}
