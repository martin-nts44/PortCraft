package portcraft.client;

import java.util.List;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import portcraft.core.Doorman;
import portcraft.core.Guest;
import portcraft.core.HostSession;
import portcraft.roles.Known;

/** Ce que l'hôte ouvre à ses amis : son monde solo, ou un serveur lancé par Portcraft. Tout se passe sur le fil principal du jeu. */
interface Place {
	/** Vrai pour un serveur séparé : l'hôte n'y joue pas forcément, et les rôles de Portcraft n'y agissent pas. */
	boolean server();

	// ---- Partage ----

	/** Rend l'endroit joignable depuis ce PC. Renvoie ce qui l'empêche, ou {@code null} si tout va bien. */
	Component prepare();

	int port();

	/** Voir {@link portcraft.core.Invite#world()}. */
	String world();

	Doorman doorman();

	/** Ce que chaque ami accepté reçoit avant d'entrer, pour comparer son jeu à celui d'ici. Appelé hors du fil du jeu. */
	byte[] card();

	/**
	 * Les numéros de protocole avec lesquels un ami peut entrer, dans l'ordre, celui d'ici compris : voir {@link portcraft.server.Protocols#nameOf}.
	 * Vide tant que la fiche n'est pas prête, ou si elle n'a pas pu être faite.
	 */
	List<Integer> accepted();

	/** Le partage démarre. */
	void shared(HostSession session);

	/**
	 * L'hôte arrête le partage : renvoie les amis présents en leur disant pourquoi, et donne leurs identifiants. Un serveur séparé ne
	 * sait pas le faire : leur liaison est simplement coupée.
	 */
	default Set<String> dismiss() {
		return Set.of();
	}

	/** Le partage est fini. */
	void unshared();

	/** Faux dès que le monde est fermé ou le serveur arrêté. */
	boolean there(Minecraft minecraft);

	/** Faux si autre chose que Portcraft a refermé l'accès, alors que l'endroit existe encore. */
	boolean reachable();

	/** Referme ce que Portcraft a ouvert, une fois les derniers amis partis. */
	void close();

	/**
	 * Prévient l'hôte.
	 *
	 * @param brief la même chose en quelques mots, s'il ne joue pas en ce moment
	 */
	void tell(Minecraft minecraft, Component message, Component brief);

	// ---- Joueurs ----

	int friends();

	/** Les amis qui attendent l'accord de l'hôte. */
	List<Guest> requests();

	void accept(Guest guest);

	void refuse(Guest guest);

	/** Tous ceux qui sont déjà venus, hôte non compris. */
	List<Known> known();

	/** Sans effet sur un serveur séparé. */
	void setRole(String id, String roleId);

	/** Déconnecte sans interdire de revenir. */
	void kick(String id);

	/** Déconnecte et interdit de revenir, sous quelque pseudo que ce soit. */
	void ban(String id);

	void unban(String id);

	/** Oublie un joueur absent : il sera traité comme un nouveau. Sans effet s'il est en jeu. */
	void forget(String id);

	/** Diffère dès que quelque chose change parmi les joueurs : un écran sait ainsi quand se redessiner. */
	Object version();
}
