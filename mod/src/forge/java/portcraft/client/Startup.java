package portcraft.client;

import net.minecraftforge.fml.common.Mod;
import portcraft.Platform;
import portcraft.core.HostSession;
import portcraft.server.Setup;
import portcraft.server.Worlds;

/** Au lancement du jeu. Jamais sur un serveur dédié : voir « clientSideOnly » dans mods.toml. */
@Mod("portcraft")
public final class Startup {
	public Startup() {
		HostSession.cleanUp(Sharing.directory());
		Setup.cleanUp(LocalServers.folder(), LocalServers.book());
		Worlds.cleanUp(Platform.gameDirectory().resolve("saves"));
		FriendMods.start();
		Updates.start();
	}
}
