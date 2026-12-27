package portcraft.core;

import java.nio.file.Path;

/**
 * Ce que la page d'invitation propose à un ami qui n'a pas encore le mod.
 *
 * @param modJar fichier du mod ; {@code null} pour ne pas le proposer
 * @param loader avec quoi joue l'hôte, comme dans {@link Situation} : la page conseille le même chargeur de mods
 */
public record Offer(Path modJar, String loader) {
	static final Offer NOTHING = new Offer(null, "fabric");
}
