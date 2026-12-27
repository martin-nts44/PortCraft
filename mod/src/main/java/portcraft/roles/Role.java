package portcraft.roles;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Ce qu'un joueur a le droit de faire dans le monde de l'hôte. */
public record Role(String id, String name, Mode mode, Set<Permission> permissions) {
	/** Regarde sans rien toucher. */
	public static final Role VISITOR = new Role("visitor", "Visitor", Mode.ADVENTURE, Set.of());
	/** Joue normalement. */
	public static final Role PLAYER = new Role("player", "Player", Mode.WORLD,
			EnumSet.complementOf(EnumSet.of(Permission.COMMANDS)));
	/** Joue et dispose des commandes. */
	public static final Role ADMIN = new Role("admin", "Admin", Mode.WORLD, EnumSet.allOf(Permission.class));

	public static final List<Role> BUILT_IN = List.of(VISITOR, PLAYER, ADMIN);
	public static final int MAX_NAME = 24;

	public Role {
		EnumSet<Permission> copy = EnumSet.noneOf(Permission.class);
		copy.addAll(permissions);
		permissions = Collections.unmodifiableSet(copy);
	}

	/** Les trois rôles d'origine ne se modifient pas. Leur nom affiché est à traduire d'après leur identifiant. */
	public boolean builtIn() {
		return BUILT_IN.stream().anyMatch(role -> role.id.equals(id));
	}

	public boolean allows(Permission permission) {
		return permissions.contains(permission);
	}

	public Role withName(String newName) {
		return new Role(id, newName, mode, permissions);
	}

	public Role withMode(Mode newMode) {
		return new Role(id, name, newMode, permissions);
	}

	public Role with(Permission permission, boolean allowed) {
		EnumSet<Permission> changed = EnumSet.noneOf(Permission.class);
		changed.addAll(permissions);
		if (allowed) changed.add(permission);
		else changed.remove(permission);
		return new Role(id, name, mode, changed);
	}
}
