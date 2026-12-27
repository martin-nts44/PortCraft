package portcraft.mods;

import java.nio.file.Path;

/**
 * Un mod de ce joueur.
 *
 * @param file son fichier dans le dossier {@code mods}, ou {@code null} s'il est livré dans un autre mod ou avec le jeu
 * @param enabled faux s'il est mis de côté, avec un nom en « .jar.disabled »
 */
public record LocalMod(String id, String name, String version, Path file, boolean enabled) {
}
