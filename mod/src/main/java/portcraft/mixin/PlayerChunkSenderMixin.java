package portcraft.mixin;

import net.minecraft.server.network.PlayerChunkSender;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import portcraft.client.OtherMods;

/** Le jeu n'occupe la liaison qu'un septième du temps avec le monde à charger : un ami attend alors que rien ne passe. */
@Mixin(PlayerChunkSender.class)
abstract class PlayerChunkSenderMixin {
	@Shadow
	@Final
	private boolean memoryConnection;

	@ModifyVariable(method = "onChunkBatchReceivedByClient", at = @At("HEAD"), argsOnly = true, require = 0)
	private float portcraft$loadFaster(float wanted) {
		return memoryConnection || !OtherMods.inPortcraftGame() || OtherMods.crowded() ? wanted : wanted * 2;
	}
}
