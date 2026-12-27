package portcraft.server;

import java.util.List;

import portcraft.server.Property.Words;
import portcraft.server.Setup.Program;

/**
 * Les serveurs qui chargent des mods et des plugins ensemble. Portcraft n'en télécharge aucun lui-même : l'un contient le serveur de
 * Mojang, l'autre passe d'abord par un miroir non officiel. Le joueur prend le fichier sur la page de l'éditeur, puis le montre.
 * Relevé du 24/12/2026.
 */
public final class Hybrids {
	/** Les adresses sont celles que chaque projet donne lui-même. */
	static final Program ARCLIGHT = new Program("Arclight", "IzzelAliz", "GPL-3.0", "https://arclight.izzel.io/");
	static final Program YOUER = new Program("Youer", "MohistMC", "GPL-3.0", "https://mohistmc.com/software/youer");

	public enum Trust {
		/** Marche souvent, pas toujours : aucun hybride n'est aussi sûr que Paper. */
		FAIR,
		/** Trop jeune, plus suivi, ou douteux sur un autre point : la note dit lequel. */
		LOW
	}

	/**
	 * Un serveur et sa page officielle.
	 *
	 * @param note ce qu'il faut savoir avant de le choisir, et quel fichier prendre
	 */
	public record Page(Program program, Trust trust, Words note) {
	}

	private Hybrids() {
	}

	/** Le plus conseillé d'abord. Vide s'il n'y a rien de fiable pour cette version. */
	public static List<Page> pages(String gameVersion, boolean neoForge) {
		if (neoForge) {
			return gameVersion.equals("1.21.1") ? List.of(
					arclight(Trust.FAIR, "Take the \"snapshot\" file for Minecraft 1.21.1 and NeoForge. Plugins made only for Paper don't work on it.",
							"Prends le fichier « snapshot » pour Minecraft 1.21.1 et NeoForge. Les plugins réservés à Paper n'y marchent pas."),
					new Page(YOUER, Trust.LOW, new Words(
							"Also runs plugins made only for Paper, but its file includes a copy of Mojang's server, which Mojang's rules don't normally allow.",
							"Accepte aussi les plugins réservés à Paper, mais son fichier contient une copie du serveur de Mojang, en principe interdite.")))
					: List.of();
		}
		return switch (gameVersion) {
			case "1.21" -> List.of(arclight(Trust.LOW, "Take the \"snapshot\" file for Minecraft 1.21.1 and Fabric: your 1.21 game can join it.",
					"Prends le fichier « snapshot » pour Minecraft 1.21.1 et Fabric : ton jeu en 1.21 peut y entrer."));
			case "1.21.1" -> List.of(arclight(Trust.FAIR, "Take the \"snapshot\" file for Minecraft 1.21.1 and Fabric. Plugins made only for Paper don't work on it.",
					"Prends le fichier « snapshot » pour Minecraft 1.21.1 et Fabric. Les plugins réservés à Paper n'y marchent pas."));
			case "1.21.11" -> List.of(arclight(Trust.LOW, "Take the file for Minecraft 1.21.11 and Fabric. Its authors no longer help with this version.",
					"Prends le fichier pour Minecraft 1.21.11 et Fabric. Ses auteurs n'aident plus sur cette version."));
			case "26.1", "26.1.1", "26.1.2" -> List.of(arclight(Trust.FAIR, "Take the \"snapshot\" file for Minecraft 26.1.2 and Fabric.",
					"Prends le fichier « snapshot » pour Minecraft 26.1.2 et Fabric."));
			case "26.3" -> List.of(arclight(Trust.LOW, "Take the file for Minecraft 26.3 and Fabric. It is very recent: expect crashes.",
					"Prends le fichier pour Minecraft 26.3 et Fabric. Il est très récent : attends-toi à des plantages."));
			default -> List.of();
		};
	}

	private static Page arclight(Trust trust, String english, String french) {
		return new Page(ARCLIGHT, trust, new Words(english, french));
	}
}
