package portcraft.mixin;

import java.net.InetAddress;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.server.LanServerPinger;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import portcraft.client.LocalWorld;
import portcraft.core.HostGate;

/** Ouverture du monde, pour Minecraft 1.21 à 26.1.2. */
@Mixin(IntegratedServer.class)
abstract class IntegratedServerMixin implements LocalWorld {
	@Unique
	private static final String PORTCRAFT$PUBLISH = "publishServer(Lnet/minecraft/world/level/GameType;ZI)Z";

	@Shadow
	private int publishedPort;

	/** Vrai seulement pendant notre propre ouverture : le bouton « Ouvrir au LAN » garde son comportement. */
	@Unique
	private boolean portcraft$localOnly;

	@Shadow
	public abstract boolean publishServer(GameType gameType, boolean cheats, int port);

	@Override
	public boolean portcraft$open(int port) {
		portcraft$localOnly = true;
		try {
			// null : les amis arrivent dans le mode de jeu du monde. false : ils n'ont pas droit aux commandes.
			return publishServer(null, false, port);
		} finally {
			portcraft$localOnly = false;
		}
	}

	@Override
	public void portcraft$close() {
		publishedPort = -1;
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
