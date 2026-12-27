package portcraft.mixin.roles;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import portcraft.roles.Profiles;

/** Un ami retrouve ses affaires, que son compte ait pu être vérifié ou non. Pour Minecraft 26.4 et 26.4.1. */
@Mixin(ServerLoginPacketListenerImpl.class)
abstract class LoginMixin {
	@Shadow
	@Final
	private MinecraftServer server;

	@Shadow
	@Final
	private Connection connection;

	/** Le jeu vient de décider qui est ce joueur, et n'en a encore rien fait. */
	@ModifyVariable(method = {"applyConnectionEncryption", "startOfflineClientVerification"}, at = @At("HEAD"), argsOnly = true)
	private GameProfile portcraft$sameAccount(GameProfile profile) {
		return Profiles.lasting(server, connection, profile);
	}
}
