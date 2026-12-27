package portcraft.mixin.roles;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.roles.Rules;

/** Par ici passent toutes les actions d'un joueur sur les blocs et avec ses objets. */
@Mixin(ServerPlayerGameMode.class)
abstract class ServerPlayerGameModeMixin {
	@Shadow
	@Final
	protected ServerPlayer player;

	@Inject(method = "handleBlockBreakAction", at = @At("HEAD"), cancellable = true)
	private void portcraft$startBreaking(BlockPos pos, ServerboundPlayerActionPacket.Action action, Direction direction, int maxY,
			int sequence, CallbackInfo info) {
		// Un abandon doit rester possible, sinon la fissure resterait affichée.
		if (action != ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK && !Rules.mayBreak(player, pos)) info.cancel();
	}

	/** Filet de sécurité : un rôle changé en plein minage, ou un autre mod qui casse des blocs à la place du joueur. */
	@Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
	private void portcraft$finishBreaking(BlockPos pos, CallbackInfoReturnable<Boolean> info) {
		if (!Rules.mayBreak(player, pos)) info.setReturnValue(false);
	}

	@Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
	private void portcraft$clickBlock(ServerPlayer user, Level level, ItemStack stack, InteractionHand hand, BlockHitResult hit,
			CallbackInfoReturnable<InteractionResult> info) {
		if (Rules.click(user, stack, hit.getBlockPos()) != Rules.Click.REFUSED) return;
		Rules.refuseClick(user, hit.getBlockPos());
		info.setReturnValue(InteractionResult.FAIL);
	}

	/** Fait comme si le joueur était accroupi : le bloc ne réagit pas, l'objet en main sert quand même. */
	@ModifyExpressionValue(method = "useItemOn", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/level/ServerPlayer;isSecondaryUseActive()Z"))
	private boolean portcraft$ignoreBlock(boolean sneaking, @Local(argsOnly = true) ServerPlayer user,
			@Local(argsOnly = true) ItemStack stack, @Local(argsOnly = true) BlockHitResult hit) {
		return sneaking || Rules.click(user, stack, hit.getBlockPos()) == Rules.Click.ITEM_ONLY;
	}

	@Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
	private void portcraft$useItem(ServerPlayer user, Level level, ItemStack stack, InteractionHand hand,
			CallbackInfoReturnable<InteractionResult> info) {
		if (!Rules.mayUseInAir(user, stack)) info.setReturnValue(InteractionResult.FAIL);
	}
}
