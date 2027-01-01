package portcraft.mixin;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import portcraft.client.MapWork;

/** Pendant la préparation d'une carte, le fil du serveur sert d'abord à créer les chunks. D'origine, en ranger peut lui prendre tout le reste du tick. */
@Mixin(ChunkMap.class)
abstract class ChunkTidyingMixin {
	/** Un cinquième de tick. Au-delà de 2000 chunks en attente, le jeu les range de toute façon : la mémoire ne peut pas se remplir. */
	@Unique
	private static final long PORTCRAFT$BRIEF = TimeUnit.MILLISECONDS.toNanos(10);

	@ModifyVariable(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At("HEAD"), argsOnly = true, require = 0)
	private BooleanSupplier portcraft$createFirst(BooleanSupplier haveTime) {
		if (!MapWork.working()) return haveTime;
		long end = System.nanoTime() + PORTCRAFT$BRIEF;
		return () -> System.nanoTime() < end && haveTime.getAsBoolean();
	}
}
