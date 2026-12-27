package portcraft.server;

import java.nio.file.Path;

/**
 * Un serveur de la liste du joueur.
 *
 * @param id choisi à l'ajout, ne change jamais
 * @param memoryMb mémoire maximale donnée à Java
 * @param created vrai si Portcraft a installé ce serveur, faux si le joueur l'avait déjà : on ne touche alors à ses réglages qu'à sa demande
 */
public record SavedServer(String id, String name, Path directory, Launch launch, ServerKind kind, String brand, String gameVersion,
		int memoryMb, boolean created) {
	public static final int MAX_NAME = 32;

	public SavedServer withName(String name) {
		return new SavedServer(id, name, directory, launch, kind, brand, gameVersion, memoryMb, created);
	}

	public SavedServer withMemory(int memoryMb) {
		return new SavedServer(id, name, directory, launch, kind, brand, gameVersion, memoryMb, created);
	}

	/** Après une mise à jour du serveur dans le même dossier. */
	public SavedServer with(Found found) {
		return new SavedServer(id, name, found.directory(), found.launch(), found.kind(), found.brand(), found.gameVersion(), memoryMb, created);
	}

	public Path plugins() {
		return directory.resolve("plugins");
	}

	public Path mods() {
		return directory.resolve("mods");
	}
}
