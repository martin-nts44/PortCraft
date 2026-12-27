package portcraft.mods;

/**
 * Où trouver un fichier sur CurseForge, d'après ce que le lanceur de l'hôte a noté. Modrinth, lui, le retrouve par son empreinte.
 *
 * @param project numéro du projet
 * @param file numéro du fichier
 * @param slug nom court de la page, ou une chaîne vide
 */
public record Origin(int project, int file, String slug) {
}
