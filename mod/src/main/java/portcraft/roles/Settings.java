package portcraft.roles;

import java.util.List;

import portcraft.Platform;

/** Les réglages de l'hôte, communs à tous ses mondes. Utilisable depuis n'importe quel fil. */
public final class Settings {
	private Settings() {
	}

	/** Lu à la première utilisation. */
	private static final class Holder {
		static final RoleBook BOOK = new RoleBook(Platform.configDirectory().resolve("portcraft.json"));
	}

	static RoleBook book() {
		return Holder.BOOK;
	}

	/** Les trois rôles d'origine, puis ceux de l'hôte. */
	public static List<Role> roles() {
		return book().roles();
	}

	/** Le rôle demandé, ou celui des nouveaux s'il a été supprimé. */
	public static Role role(String id) {
		return book().role(id);
	}

	/** Crée et enregistre un rôle qui a, au départ, les droits d'un joueur normal. */
	public static Role create(String name) {
		return book().create(name);
	}

	/** Enregistre un rôle modifié. S'applique aussitôt aux joueurs présents. Sans effet sur les rôles d'origine. */
	public static void save(Role role) {
		book().save(role);
		Players.rolesChanged();
	}

	/** Ceux qui avaient ce rôle reçoivent celui des nouveaux. Sans effet sur les rôles d'origine. */
	public static void delete(String id) {
		book().delete(id);
		Players.rolesChanged();
	}

	/** Vrai si l'hôte doit accepter chaque joueur qui vient pour la première fois. */
	public static boolean askBeforeEntry() {
		return book().askBeforeEntry();
	}

	public static void askBeforeEntry(boolean ask) {
		book().askBeforeEntry(ask);
	}

	/** Vrai si Portcraft s'installe lui-même dans sa nouvelle version, quand le jeu se ferme. */
	public static boolean updateAlone() {
		return book().updateAlone();
	}

	public static void updateAlone(boolean alone) {
		book().updateAlone(alone);
	}

	/** Le rôle donné à qui entre pour la première fois. */
	public static Role newcomerRole() {
		return book().newcomerRole();
	}

	public static void newcomerRole(String id) {
		book().newcomerRole(id);
		Players.rolesChanged();
	}
}
