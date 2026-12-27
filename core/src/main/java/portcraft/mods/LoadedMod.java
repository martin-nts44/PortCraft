package portcraft.mods;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * Un mod que ce jeu a chargé, tel que le chargeur le décrit.
 *
 * @param file son fichier dans le dossier {@code mods}, ou {@code null} s'il est livré dans un autre mod ou avec le jeu
 * @param inside identifiant du mod qui le contient, ou une chaîne vide
 * @param aliases les autres identifiants sous lesquels un mod peut le demander
 * @param needs identifiants des mods sans lesquels il ne démarre pas
 * @param display vrai s'il se dit réservé à l'affichage. Ce n'est qu'un indice : certains ajoutent quand même du contenu
 * @param roots les dossiers de ses fichiers, pour y chercher « assets » et « data »
 */
public record LoadedMod(String id, String name, String version, Path file, String inside, Set<String> aliases, Set<String> needs, boolean display,
		List<Path> roots) {
	public LoadedMod {
		name = Bounds.clean(name, Bounds.NAME);
		version = Bounds.clean(version, Bounds.VERSION);
		aliases = Set.copyOf(aliases);
		needs = Set.copyOf(needs);
		roots = List.copyOf(roots);
	}

	LocalMod local() {
		return new LocalMod(id, name.isEmpty() ? id : name, version, file, true);
	}
}
