package portcraft.core;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/**
 * Les skins des comptes hors ligne. Leur lanceur remplace Mojang par un petit serveur sur le PC du joueur, qui ne connaît que lui : les
 * skins des autres y sont introuvables, et le sien est à une adresse que personne d'autre ne peut ouvrir.
 */
public final class Skins {
	/** Le lanceur garde la vraie adresse à la suite de la sienne : « http://127.0.0.1:50957/https/sessionserver.mojang.com ». */
	private static final String DETOUR = "/https/";

	private Skins() {
	}

	/** L'adresse d'origine si le lanceur l'a détournée vers ce PC, sinon la même. */
	public static URI direct(URI address) {
		String path = address.getRawPath();
		if (!here(address.getHost()) || path == null || !path.startsWith(DETOUR)) return address;
		String target = path.substring(DETOUR.length()) + (address.getRawQuery() == null ? "" : "?" + address.getRawQuery());
		try {
			// En morceaux : écrit d'un seul tenant dans le programme, ce début d'adresse serait détourné lui aussi.
			URI real = new URI(String.join("://", "https", target));
			return real.getHost() == null ? address : real;
		} catch (URISyntaxException e) {
			return address;
		}
	}

	/**
	 * Vrai si ce skin n'existe que sur le PC du joueur : les autres ne le verraient pas, et son adresse contient souvent le chemin d'un fichier.
	 *
	 * @param textures la propriété « textures » du joueur, telle que le jeu la transmet
	 */
	public static boolean onlyHere(String textures) {
		try {
			JsonObject json = JsonParser.parseString(new String(Base64.getDecoder().decode(textures), StandardCharsets.UTF_8)).getAsJsonObject();
			String skin = json.getAsJsonObject("textures").getAsJsonObject("SKIN").get("url").getAsString();
			return here(URI.create(skin).getHost());
		} catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException | ClassCastException | NullPointerException | JsonParseException e) {
			// Pas de skin, ou un texte illisible : rien à cacher.
			return false;
		}
	}

	private static boolean here(String host) {
		return host != null && (host.equalsIgnoreCase("localhost") || host.startsWith("127.") || host.equals("[::1]"));
	}
}
