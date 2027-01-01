package portcraft.client;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import portcraft.Platform;
import portcraft.core.HostSession;
import portcraft.server.Setup;
import portcraft.server.Worlds;

/** Au lancement du jeu. */
@Mod(value = "portcraft_neoforge", dist = Dist.CLIENT)
public final class Startup {
	public Startup() {
		HostSession.cleanUp(Sharing.directory());
		Setup.cleanUp(LocalServers.folder(), LocalServers.book());
		Worlds.cleanUp(Platform.gameDirectory().resolve("saves"));
		FriendMods.start();
		Updates.start();
	}
}
