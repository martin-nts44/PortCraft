package portcraft.client;

import net.fabricmc.api.ClientModInitializer;
import portcraft.Platform;
import portcraft.core.HostSession;
import portcraft.server.Setup;
import portcraft.server.Worlds;

/** Au lancement du jeu. */
public final class Startup implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		HostSession.cleanUp(Sharing.directory());
		Setup.cleanUp(LocalServers.folder(), LocalServers.book());
		Worlds.cleanUp(Platform.gameDirectory().resolve("saves"));
		FriendMods.start();
		Updates.start();
	}
}
