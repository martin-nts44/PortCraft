package portcraft.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Pour Minecraft 1.21 et 1.21.1. Un chunk à ranger dont un voisin a encore besoin repart au bout de la file, que le jeu relit aussitôt : il tourne en
 * rond tant qu'il a du temps. Si ce voisin attend justement ce fil pour finir, il est perdu : à la fermeture du monde, le jeu se donne un temps sans
 * fin et reste bloqué pour toujours sur « Sauvegarde du monde ». Préparer une carte rend ce cas courant. Corrigé dans le jeu en 1.21.2.
 */
@Mixin(ChunkMap.class)
abstract class ChunkRetryMixin {
	/** Ceux à revoir au prochain passage. Sur le fil du serveur seulement. */
	@Unique
	private List<Runnable> portcraft$later = new ArrayList<>();

	@Shadow
	private void scheduleUnload(long pos, ChunkHolder holder) {
		throw new AssertionError();
	}

	@Inject(method = "scheduleUnload", at = @At("HEAD"), cancellable = true, require = 0)
	private void portcraft$waitForNextTime(long pos, ChunkHolder holder, CallbackInfo info) {
		if (holder.getGenerationRefCount() == 0) return;
		portcraft$later.add(() -> scheduleUnload(pos, holder));
		info.cancel();
	}

	@Inject(method = "processUnloads", at = @At("HEAD"), require = 0)
	private void portcraft$tryAgain(BooleanSupplier haveTime, CallbackInfo info) {
		if (portcraft$later.isEmpty()) return;
		List<Runnable> now = portcraft$later;
		portcraft$later = new ArrayList<>();
		now.forEach(Runnable::run);
	}
}
