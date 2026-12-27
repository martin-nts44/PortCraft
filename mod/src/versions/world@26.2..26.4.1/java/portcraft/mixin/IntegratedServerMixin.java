package portcraft.mixin;

import java.net.InetAddress;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.server.LanServerPinger;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import portcraft.client.LocalWorld;
import portcraft.core.HostGate;

/** Ouverture du monde, pour Minecraft 26.2 et suivantes. */
@Mixin(IntegratedServer.class)
abstract class IntegratedServerMixin implements LocalWorld {
	@Unique
	private static final String PORTCRAFT$PUBLISH = "publishServer(Lnet/minecraft/server/MinecraftServer$MultiplayerScope;I)Z";

	/** Vrai seulement pendant notre propre ouverture : l'ouverture au réseau local du jeu garde son comportement. */
	@Unique
	private boolean portcraft$localOnly;

	@Shadow
	public abstract boolean publishServer(MinecraftServer.MultiplayerScope scope, int port);

	@Shadow
	public abstract boolean unpublishServer();

	@Override
	public boolean portcraft$open(int port) {
		portcraft$localOnly = true;
		try {
			// Le droit aux commandes des invités reste celui choisi dans les options du monde.
			return publishServer(MinecraftServer.MultiplayerScope.LAN, port);
		} finally {
			portcraft$localOnly = false;
		}
	}

	@Override
	public void portcraft$close() {
		unpublishServer();
	}

	@ModifyArg(method = PORTCRAFT$PUBLISH, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/network/ServerConnectionListener;startTcpServerListener(Ljava/net/InetAddress;I)V"))
	private InetAddress portcraft$listenOnThisPcOnly(InetAddress address) {
		return portcraft$localOnly ? HostGate.THIS_PC : address;
	}

	@WrapWithCondition(method = PORTCRAFT$PUBLISH, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/server/LanServerPinger;start()V"))
	private boolean portcraft$announceOnLan(LanServerPinger pinger) {
		return !portcraft$localOnly;
	}
}
