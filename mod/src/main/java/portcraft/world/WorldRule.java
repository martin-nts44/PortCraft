package portcraft.world;

import net.minecraft.network.chat.Component;

/**
 * Une règle du jeu de la version en cours, avec sa valeur du moment.
 *
 * @param name son nom dans la commande /gamerule, qui a changé en 1.21.11
 * @param key la clé de sa traduction dans Minecraft
 * @param yesNo vrai si elle se règle par oui ou non : 1 ou 0
 * @param initial sa valeur dans un monde neuf
 */
public record WorldRule(String name, String key, Component group, boolean yesNo, int min, int max, int initial, int value) {
	public boolean on() {
		return value != 0;
	}

	String write(int wanted) {
		return yesNo ? String.valueOf(wanted != 0) : Integer.toString(wanted);
	}
}
