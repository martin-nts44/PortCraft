package portcraft.core;

import java.io.IOException;

/** Échec prévu, avec une raison que l'interface sait expliquer au joueur. */
public final class PortcraftException extends IOException {
	public enum Reason {
		/** Le texte collé n'est pas un code d'invitation complet. */
		BAD_CODE,
		/** Le partage a été arrêté, ou le code vient d'une ancienne session. */
		INVITE_EXPIRED,
		/** L'invitation vient d'une version de Portcraft qui ne se comprend pas avec celle-ci. */
		OTHER_MOD_VERSION,
		/** L'hôte n'a pas voulu laisser entrer ce joueur. */
		REFUSED,
		/** L'hôte a banni ce joueur. */
		BANNED,
		/** L'hôte n'a pas répondu à temps à la demande d'entrée. */
		NO_ANSWER,
		/** Après avoir lu la fiche de l'hôte, l'ami a choisi de ne pas entrer. */
		DECLINED,
		/** L'ami a mis trop de temps à lire la fiche de l'hôte. */
		TOO_SLOW,
		/** Pas d'accès à Internet, ou relais injoignable. */
		NETWORK,
		/** Aucun outil de connexion n'existe pour ce système. */
		UNSUPPORTED_SYSTEM,
		/** Le serveur à partager ne répond pas sur ce PC. */
		GAME_UNREACHABLE,
		/** L'outil de connexion n'a pas pu être téléchargé. */
		DOWNLOAD_FAILED,
		/** Le fichier téléchargé ne correspond pas à l'empreinte attendue. */
		CHECKSUM_MISMATCH,
		/** Trop de partages ouverts en peu de temps : le relais demande d'attendre. */
		TUNNEL_BUSY,
		/** Le tunnel n'a pas démarré. */
		TUNNEL_FAILED,
		/** Le tunnel s'est arrêté alors que le monde était partagé. */
		TUNNEL_LOST
	}

	private static final long serialVersionUID = 1L;

	private final Reason reason;

	public PortcraftException(Reason reason, String detail) {
		super(detail);
		this.reason = reason;
	}

	public PortcraftException(Reason reason, String detail, Throwable cause) {
		super(detail, cause);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
