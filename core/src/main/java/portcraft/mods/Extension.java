package portcraft.mods;

import java.util.List;

/**
 * Des valeurs que des mods NeoForge ajoutent à une énumération du jeu, et que les deux joueurs doivent avoir dans le même ordre.
 *
 * @param type nom de la classe
 * @param flow comme dans {@link Channel}
 */
public record Extension(String type, String flow, List<String> values) {
	public Extension {
		values = List.copyOf(values);
	}
}
