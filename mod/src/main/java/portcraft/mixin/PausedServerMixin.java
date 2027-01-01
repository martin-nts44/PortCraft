package portcraft.mixin;

import java.util.function.BooleanSupplier;

import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.MapWork;

/** Pour préparer la carte. En pause, le jeu continue à créer les chunks qu'on lui demande, mais n'en libère plus aucun : préparer une carte remplirait la mémoire. */
@Mixin(IntegratedServer.class)
abstract class PausedServerMixin {
	/**
	 * Sur le fil du serveur, à chaque tick en pause. « false » : ni apparitions, ni pousses, ni heure qui avance, seulement le rangement.
	 * {@link ChunkTidyingMixin} l'empêche d'y passer tout le tick.
	 */
	@Inject(method = "tickServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/server/IntegratedServer;tickPaused()V"))
	private void portcraft$freeChunks(BooleanSupplier haveTime, CallbackInfo info) {
		if (!MapWork.working()) return;
		for (ServerLevel level : ((MinecraftServer) (Object) this).getAllLevels()) {
			level.getChunkSource().tick(haveTime, false);
			// Les animaux d'un chunk libéré attendent à part. Un autre mod peut avoir remplacé ce gestionnaire.
			PersistentEntitySectionManager<Entity> entities = ((LevelEntitiesAccessor) level).portcraft$entities();
			if (entities != null) entities.tick();
		}
	}

	/** Avant que le monde se ferme. */
	@Inject(method = "halt", at = @At("HEAD"))
	private void portcraft$stopMap(CallbackInfo info) {
		MapWork.closing();
	}
}
