package portcraft.core;

import java.util.regex.Pattern;

/**
 * Avec quoi un ami joue. C'est son jeu qui l'annonce : à montrer et à comparer, sans en faire une preuve.
 *
 * @param protocol numéro de protocole de Minecraft
 * @param gameVersion version de Minecraft, comme « 1.21.1 »
 * @param loader chargeur de mods, en minuscules : « fabric », « neoforge »...
 */
public record Situation(int protocol, String gameVersion, String loader) {
	private static final Pattern LOADER = Pattern.compile("[a-z]{1,16}");

	public Situation {
		if (!Invite.validVersion(gameVersion)) throw new IllegalArgumentException("gameVersion");
		if (!LOADER.matcher(loader).matches()) throw new IllegalArgumentException("loader");
	}
}
