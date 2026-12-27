package portcraft.mods;

/**
 * Un canal par lequel un mod parle à l'autre joueur.
 *
 * @param phase « configuration » ou « play »
 * @param flow « clientbound » (vers l'ami), « serverbound » (vers l'hôte), ou vide pour les deux sens
 * @param optional faux si le mod exige d'être des deux côtés. Toujours vrai sur Fabric, qui n'a pas cette notion
 */
public record Channel(String id, String phase, String version, String flow, boolean optional) {
	public Channel {
		// Raccourcie des deux côtés de la même façon : deux versions égales le restent.
		version = Bounds.clean(version, Bounds.VERSION);
	}

	/** Vrai si ce chargeur compare lui-même les canaux avant de laisser entrer. */
	static boolean compared(String loader) {
		return loader.equals("neoforge") || loader.equals("forge");
	}

	String namespace() {
		return GameContent.namespace(id);
	}

	/** Vrai si un joueur s'en sert pour parler à l'hôte. */
	boolean toHost() {
		return !flow.equals("clientbound");
	}
}
