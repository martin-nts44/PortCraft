package portcraft.server;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import portcraft.server.Setup.Program;

/** Ce que Portcraft peut encore ajouter à un nouveau serveur, à côté de {@link LuckPerms} et de {@link OtherVersions}. */
public enum Addition {
	/** Laisse entrer les comptes hors ligne, l'hôte compris, et leur rend un skin que tous voient. Le serveur ne vérifie alors plus les comptes. */
	OFFLINE_ACCOUNTS("ghrZDhGW", "skinrestorer", Set.of("26.4.1"),
			new Program("SkinRestorer", "Lionarius", "MIT", "https://modrinth.com/mod/skinrestorer"),
			"TsLS8Py5", Set.of("26.4.1"),
			new Program("SkinsRestorer", "SRTeam", "GPL-3.0", "https://modrinth.com/plugin/skinsrestorer")),
	/** Dessine les paysages lointains, et prépare la carte d'un serveur à mods : voir {@link Pregeneration}. En 1.21.7, seule une version d'essai existe. */
	DISTANT_HORIZONS("uCdwusMi", "distanthorizons", Set.of("1.21", "1.21.2", "1.21.7"),
			new Program("Distant Horizons", "James Seibel", "LGPL-3.0", "https://modrinth.com/mod/distanthorizons"),
			"IjY7seTG", Set.of("26.3", "26.4", "26.4.1"),
			new Program("Distant Horizons Support", "Jckf", "GPL-3.0", "https://modrinth.com/plugin/distant-horizons-support"));

	private final String mod;
	private final String modId;
	private final Set<String> modAbsent;
	private final Program modProgram;
	private final String plugin;
	private final Set<String> pluginAbsent;
	private final Program pluginProgram;

	/** @param modAbsent les versions du jeu où ce mod manque, au 27 décembre 2026 ; {@code pluginAbsent} de même */
	Addition(String mod, String modId, Set<String> modAbsent, Program modProgram, String plugin, Set<String> pluginAbsent, Program pluginProgram) {
		this.mod = mod;
		this.modId = modId;
		this.modAbsent = modAbsent;
		this.modProgram = modProgram;
		this.plugin = plugin;
		this.pluginAbsent = pluginAbsent;
		this.pluginProgram = pluginProgram;
	}

	/** Vrai si cet ajout existe pour ce serveur. Ne demande rien au réseau. */
	public boolean available(ServerKind kind, String brand, String gameVersion) {
		if (gameVersion == null || !Modrinth.VERSIONS.contains(gameVersion)) return false;
		if (kind.plugins()) return !pluginAbsent.contains(gameVersion);
		String loader = kind.mods() ? Modrinth.loader(brand) : null;
		return ("fabric".equals(loader) || "neoforge".equals(loader)) && !modAbsent.contains(gameVersion);
	}

	/** Le programme qui sera téléchargé : un plugin si le serveur en charge, sinon un mod. */
	Program program(ServerKind kind) {
		return kind.plugins() ? pluginProgram : modProgram;
	}

	/** Regarde dans les fichiers du dossier de mods, et non leur nom : hors du fil du jeu. Faux si le dossier ne se lit pas. */
	boolean hasMod(SavedServer server) {
		if (!server.kind().mods()) return false;
		try {
			for (Path file : JarInfo.jars(server.mods(), false)) if (JarInfo.mod(file).names().contains(modId)) return true;
		} catch (ServerException e) {
			// L'installation dira mieux ce qui ne va pas.
		}
		return false;
	}

	/** Bloquant : hors du fil du jeu. */
	Modrinth.Installed install(SavedServer server, Progress progress) throws ServerException {
		if (!available(server.kind(), server.brand(), server.gameVersion())) {
			throw new ServerException(ServerException.Reason.NOT_AVAILABLE, modId + " : rien pour " + server.brand() + " " + server.gameVersion());
		}
		// Copié avec les mods de l'hôte : le garder évite que son jeu et son serveur n'aient pas la même version.
		if (!server.kind().plugins() && hasMod(server)) return new Modrinth.Installed(List.of(), true, true, List.of());
		return Modrinth.install(server.kind().plugins() ? plugin : mod, server, progress);
	}
}
