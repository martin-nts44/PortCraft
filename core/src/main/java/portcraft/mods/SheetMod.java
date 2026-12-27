package portcraft.mods;

import java.util.List;

/**
 * Un mod de l'hôte que son ami doit avoir aussi, ou que l'on conseille.
 *
 * @param file nom du fichier chez l'hôte : à montrer, jamais employé pour écrire
 * @param sha512 vide si l'hôte n'a pas pu la calculer
 * @param needs identifiants des mods dont il a besoin
 * @param origin {@code null} si rien ne dit d'où vient le fichier
 * @param advised vrai s'il est seulement conseillé
 */
public record SheetMod(String id, String name, String version, String file, long size, String sha512, List<String> needs, Origin origin,
		boolean advised) {
	public SheetMod {
		needs = List.copyOf(needs);
	}
}
