package portcraft.mods;

/**
 * Une différence entre les mods de l'hôte et ceux de son ami, qui compte pour entrer.
 *
 * @param blocking vrai si le jeu refusera l'entrée, ou si le contenu serait faux, tant que rien ne change
 * @param host le mod chez l'hôte, ou {@code null} pour {@link Kind#EXTRA}
 * @param mine le mod chez l'ami, ou {@code null} pour {@link Kind#MISSING}
 */
public record Finding(Kind kind, boolean blocking, SheetMod host, LocalMod mine) {
	public enum Kind {
		/** L'ami ne l'a pas. */
		MISSING,
		/** L'ami l'a, dans la bonne version, mais mis de côté. */
		DISABLED,
		/** L'ami l'a, dans une autre version. */
		OTHER_VERSION,
		/** L'ami l'a, l'hôte non, et cela empêche d'entrer. */
		EXTRA,
		/** Même mod, même version, mais un contenu différent : un réglage n'est pas le même des deux côtés. */
		SETTINGS,
		/** Utile des deux côtés, sans empêcher d'entrer. */
		ADVISED,
		/** Un mod change les blocs du jeu lui-même : certains blocs pourraient s'afficher de travers. */
		BLOCK_STATES
	}

	/** Vrai si l'ami a déjà ce mod dans la bonne version, mais mis de côté : il suffit de l'activer, sans rien télécharger. */
	public boolean onlyAsleep() {
		return kind == Kind.DISABLED
				|| kind == Kind.ADVISED && mine != null && mine.file() != null && !mine.enabled() && !host.version().isBlank() && mine.version().equals(host.version());
	}

	/** Le nom à montrer. */
	public String name() {
		return host != null ? host.name() : mine != null ? mine.name() : "";
	}

	public String id() {
		return host != null ? host.id() : mine != null ? mine.id() : "";
	}
}
