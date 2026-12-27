package portcraft.server;

import java.io.IOException;

/** Échec prévu, avec une raison que l'interface sait expliquer au joueur. */
public final class ServerException extends IOException {
	public enum Reason {
		/** Rien dans ce dossier ou ce fichier ne ressemble à un serveur Minecraft. */
		NOT_A_SERVER,
		/** C'est le jeu lui-même, un mod ou un plugin, et non un serveur. */
		OTHER_JAR,
		/** Velocity, BungeeCord ou Waterfall : ils relient des serveurs mais n'en sont pas. */
		PROXY,
		/** L'installateur de NeoForge ou de Forge : il faut l'installer avant de pouvoir le lancer. */
		INSTALLER,
		/** Plusieurs serveurs possibles dans ce dossier : il faut choisir le fichier. */
		SEVERAL_SERVERS,
		/** Le joueur n'a pas encore accepté le contrat de Minecraft. */
		EULA,
		PORT_IN_USE,
		/** Java n'a pas obtenu la mémoire demandée, ou le serveur en a manqué. */
		MEMORY,
		/** Ce serveur demande une version de Java plus récente que celle du jeu. */
		JAVA_TOO_OLD,
		/** Le monde est déjà ouvert par un autre programme. */
		WORLD_IN_USE,
		/** Le monde vient d'une version de Minecraft plus récente que le serveur. */
		WORLD_TOO_NEW,
		/** Le monde d'un serveur vient d'une version de Minecraft plus récente que ce jeu. */
		GAME_TOO_OLD,
		/** Le monde contient un lien vers un autre dossier : le suivre serait risqué, et l'oublier donnerait une copie incomplète. */
		WORLD_LINKED,
		/** Le serveur s'est arrêté tout seul. */
		CRASHED,
		/** Aucun serveur de ce type n'existe pour cette version de Minecraft. */
		NOT_AVAILABLE,
		/** ViaFabricPlus est déjà parmi les mods du joueur : avec ViaFabric, le jeu ne démarrerait plus. */
		VIA_FABRIC_PLUS,
		/** Avec ces mods-là, le jeu ne démarrerait plus. */
		MODS_CLASH,
		/** Un changement de mods a été coupé au milieu : il faut le finir avant d'en faire un autre. */
		MODS_HALF_DONE,
		NETWORK,
		/** L'installateur du serveur a échoué, sans que l'on sache dire pourquoi. */
		INSTALL_FAILED,
		/** Le fichier téléchargé ne correspond pas à l'empreinte annoncée. */
		CHECKSUM_MISMATCH,
		DISK_FULL,
		/** Un fichier n'a pas pu être lu ou écrit. */
		FILES,
		CANCELLED
	}

	private static final long serialVersionUID = 1L;

	private final Reason reason;

	public ServerException(Reason reason, String detail) {
		super(detail);
		this.reason = reason;
	}

	public ServerException(Reason reason, String detail, Throwable cause) {
		super(detail, cause);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
