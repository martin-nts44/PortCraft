package portcraft.roles;

/** Ce qu'un rôle peut autoriser. Tout ce qui n'est pas accordé est refusé par le monde de l'hôte. */
public enum Permission {
	/** Casser et poser : blocs, liquides, feu, cadres, véhicules. */
	BUILD,
	/** Ouvrir ce qui contient des objets. */
	CONTAINERS,
	/** Portes, boutons, villageois, animaux : tout autre usage du monde. */
	USE,
	/** Blesser les autres joueurs, de près ou de loin. */
	HIT_PLAYERS,
	/** Blesser les créatures, de près ou de loin. */
	HIT_MOBS,
	/** Commandes de maître du jeu : /gamemode, /tp, /give... */
	COMMANDS
}
