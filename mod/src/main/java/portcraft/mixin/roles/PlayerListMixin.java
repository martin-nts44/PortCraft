package portcraft.mixin.roles;

import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Players;
import portcraft.world.FriendLimits;

@Mixin(PlayerList.class)
abstract class PlayerListMixin {
	/** Avant tout le reste : les premiers messages envoyés au joueur contiennent déjà ses droits. */
	@Inject(method = "placeNewPlayer", at = @At("HEAD"))
	private void portcraft$arriving(Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo info) {
		Players.arriving(((PlayerList) (Object) this).getServer(), connection, player);
	}

	@Inject(method = "placeNewPlayer", at = @At("RETURN"))
	private void portcraft$entered(Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo info) {
		if (connection.isMemoryConnection()) Players.hostEntered(player);
		Players.entered(player);
		FriendLimits.entered(((PlayerList) (Object) this).getServer(), player);
	}

	/** Le jeu s'arrête à huit joueurs en solo. Dans un monde partagé, la limite choisie par l'hôte a déjà été vérifiée. */
	@Inject(method = "canBypassPlayerLimit", at = @At("HEAD"), cancellable = true)
	private void portcraft$moreThanEight(CallbackInfoReturnable<Boolean> info) {
		if (Players.countsPlayers(((PlayerList) (Object) this).getServer())) info.setReturnValue(true);
	}

	@Inject(method = "remove", at = @At("RETURN"))
	private void portcraft$left(ServerPlayer player, CallbackInfo info) {
		Players.left(player);
	}

	/** Le ping affiché avec Tab n'est envoyé aux joueurs que toutes les 30 secondes : ici, toutes les 5 secondes. */
	@ModifyConstant(method = "tick", constant = @Constant(intValue = 600), require = 0)
	private int portcraft$freshPing(int ticks) {
		return 100;
	}
}
