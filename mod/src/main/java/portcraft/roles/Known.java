package portcraft.roles;

/** Un joueur déjà entré dans ce monde. {@code id} l'identifie sûrement ; son pseudo peut changer. */
public record Known(String id, String name, String roleId, boolean banned, boolean online) {
}
