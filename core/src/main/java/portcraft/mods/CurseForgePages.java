package portcraft.mods;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Fabrique les adresses des pages de CurseForge à ouvrir dans le navigateur du joueur, à sa demande. Portcraft lui-même n'envoie jamais
 * rien à ce site : ses conditions interdisent les programmes sans clé. L'hôte ne donne que des numéros, contrôlés ici, jamais une adresse.
 */
public final class CurseForgePages {
	private static final String SITE = "https://www.curseforge.com/";
	private static final String MODS = SITE + "minecraft/mc-mods/";
	private static final Pattern SLUG = Pattern.compile("[a-z0-9_-]{1,100}");
	private static final int MAX_TEXT = 60;

	private CurseForgePages() {
	}

	/** La page qui donne exactement ce fichier, ou {@code null} s'il manque de quoi la trouver. */
	public static String file(Origin origin) {
		return origin != null && slug(origin) && origin.file() > 0 ? MODS + origin.slug() + "/download/" + origin.file() : null;
	}

	/** La page du mod, où le joueur choisit lui-même le fichier, ou {@code null}. */
	public static String project(Origin origin) {
		if (origin == null) return null;
		if (slug(origin)) return MODS + origin.slug();
		return origin.project() > 0 ? SITE + "projects/" + origin.project() : null;
	}

	private static boolean slug(Origin origin) {
		return origin.slug() != null && SLUG.matcher(origin.slug()).matches();
	}

	/** La recherche du site, texte déjà tapé. */
	public static String search(String text, boolean plugins, String loader, String gameVersion) {
		String clean = text.replaceAll("[\\p{C}\\s]+", " ").strip();
		if (clean.codePointCount(0, clean.length()) > MAX_TEXT) clean = clean.substring(0, clean.offsetByCodePoints(0, MAX_TEXT));
		// Les numéros sont ceux du site. Un chargeur inconnu ne filtre rien.
		String type = plugins ? "" : switch (loader) {
			case "forge" -> "&gameVersionTypeId=1";
			case "fabric" -> "&gameVersionTypeId=4";
			case "quilt" -> "&gameVersionTypeId=5";
			case "neoforge" -> "&gameVersionTypeId=6";
			default -> "";
		};
		return SITE + "minecraft/search?class=" + (plugins ? "bukkit-plugins" : "mc-mods") + "&page=1&pageSize=20&sortBy=relevancy&version=" + encode(gameVersion)
				+ type + "&search=" + encode(clean);
	}

	private static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
	}
}
