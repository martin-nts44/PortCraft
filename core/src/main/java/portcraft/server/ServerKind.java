package portcraft.server;

/** Ce qu'un serveur sait charger. */
public enum ServerKind {
	/** Le serveur de Mojang : ni mods ni plugins. */
	VANILLA(false, false),
	/** Paper, Purpur, Spigot et leurs proches : des plugins, que les joueurs n'ont pas à installer. */
	PLUGINS(false, true),
	/** Fabric, NeoForge ou Forge : des mods, à installer aussi chez les joueurs s'ils ajoutent du contenu. */
	MODS(true, false),
	/** Les deux à la fois. Pratique, mais moins stable : ni les mods ni les plugins ne sont prévus pour. */
	HYBRID(true, true);

	private final boolean mods;
	private final boolean plugins;

	ServerKind(boolean mods, boolean plugins) {
		this.mods = mods;
		this.plugins = plugins;
	}

	public boolean mods() {
		return mods;
	}

	public boolean plugins() {
		return plugins;
	}
}
