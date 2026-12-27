package portcraft.mixin.roles;

import java.util.function.Consumer;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraftforge.common.extensions.IForgeServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import portcraft.roles.Rules;

/**
 * Les mods Forge ouvrent leurs conteneurs par cette seconde méthode, que Minecraft n'a pas. Forge l'écrit dans une interface, où Mixin
 * n'injecte rien d'ordinaire : le joueur en reçoit sa propre version, qui passe ensuite la main à celle de Forge.
 */
@Mixin(ServerPlayer.class)
abstract class ModdedMenuMixin implements IForgeServerPlayer {
	@Override
	public void openMenu(MenuProvider provider, Consumer<FriendlyByteBuf> data) {
		if (Rules.mayOpen((ServerPlayer) (Object) this, provider)) IForgeServerPlayer.super.openMenu(provider, data);
	}
}
