package portcraft.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.FriendMods;
import portcraft.client.LocalServers;
import portcraft.client.MapWork;
import portcraft.client.MenuButtons;
import portcraft.client.Pings;
import portcraft.client.Sharing;
import portcraft.client.Updates;
import portcraft.world.FriendLimits;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Inject(method = "tick", at = @At("TAIL"))
	private void portcraft$followSharing(CallbackInfo info) {
		LocalServers.tick((Minecraft) (Object) this);
		Sharing.tick((Minecraft) (Object) this);
		Pings.tick((Minecraft) (Object) this);
		FriendMods.tick((Minecraft) (Object) this);
		Updates.tick((Minecraft) (Object) this);
		MapWork.tick((Minecraft) (Object) this);
		FriendLimits.tick(((Minecraft) (Object) this).getSingleplayerServer());
		MenuButtons.followMultiplayer();
	}

	/** Le joueur quitte le jeu : son serveur enregistre pendant que la fenêtre se ferme. Selon la version, le jeu passe ici deux fois. */
	@Inject(method = "stop", at = @At("HEAD"))
	private void portcraft$stopServer(CallbackInfo info) {
		LocalServers.stop();
		Updates.stop();
	}
}
