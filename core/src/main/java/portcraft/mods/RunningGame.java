package portcraft.mods;

import java.util.List;

/**
 * Le jeu dans lequel tourne Portcraft.
 *
 * @param protocol numéro de protocole de Minecraft
 * @param loader « fabric », « neoforge » ou « forge »
 */
public record RunningGame(String version, int protocol, String loader, String loaderVersion, List<LoadedMod> mods, GameContent content) {
	public RunningGame {
		mods = List.copyOf(mods);
	}
}
