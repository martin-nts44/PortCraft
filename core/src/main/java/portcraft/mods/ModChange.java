package portcraft.mods;

import java.nio.file.Path;

/**
 * Un changement accepté par le joueur, à faire quand le jeu sera fermé.
 *
 * @param mine le fichier actuel du joueur, ou {@code null} pour {@link Action#INSTALL}
 * @param ready le fichier déjà téléchargé et contrôlé, pour {@link Action#INSTALL} et {@link Action#REPLACE} ; sinon {@code null}
 */
public record ModChange(Action action, String id, String name, Path mine, Path ready) {
	public enum Action { INSTALL, ENABLE, DISABLE, REPLACE }
}
