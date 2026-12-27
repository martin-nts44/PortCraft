package portcraft.mixin;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.repository.PackRepository;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import portcraft.client.Assets;

/** Fait lire au jeu les images du mod. C'est d'habitude le travail de Fabric API, que Portcraft n'impose pas. */
@Mixin(PackRepository.class)
abstract class PackRepositoryMixin {
	@Inject(method = "openAllSelected", at = @At("RETURN"), cancellable = true)
	private void portcraft$addOwnImages(CallbackInfoReturnable<List<PackResources>> info) {
		// Les mondes ont aussi un dépôt de packs, pour les données : seul celui de l'affichage nous concerne.
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft == null || minecraft.getResourcePackRepository() != (Object) this) return;
		PackResources own = Assets.open();
		if (own == null) return;
		// En premier, donc le moins prioritaire : un pack de ressources peut redessiner notre icône.
		List<PackResources> packs = new ArrayList<>(info.getReturnValue().size() + 1);
		packs.add(own);
		packs.addAll(info.getReturnValue());
		info.setReturnValue(List.copyOf(packs));
	}
}
