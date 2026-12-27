package portcraft.server;

import java.nio.file.Path;

/**
 * Un serveur reconnu dans un dossier, ou qui vient d'y être installé.
 *
 * @param brand son nom, comme « Paper » ou « NeoForge »
 * @param gameVersion version de Minecraft, ou {@code null} si rien ne l'indique avant le premier lancement
 */
public record Found(Path directory, Launch launch, ServerKind kind, String brand, String gameVersion) {
}
