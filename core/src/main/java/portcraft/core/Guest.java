package portcraft.core;

import java.util.regex.Pattern;

/**
 * Un ami qui se présente à la porte.
 *
 * @param id empreinte de la clé de son installation, prouvée par signature : contrairement au pseudo, elle ne s'imite pas
 * @param name pseudo annoncé, à comparer à celui utilisé ensuite en jeu
 * @param situation avec quoi il joue
 */
public record Guest(String id, String name, Situation situation) {
	/** Les pseudos que Minecraft accepte. */
	private static final Pattern NAME = Pattern.compile("[!-~]{1,16}");

	public Guest {
		if (!validName(name)) throw new IllegalArgumentException("pseudo");
	}

	static boolean validName(String name) {
		return NAME.matcher(name).matches();
	}
}
