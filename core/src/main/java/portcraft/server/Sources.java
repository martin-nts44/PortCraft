package portcraft.server;

import java.net.URI;
import java.util.Locale;

/**
 * Les sites officiels où l'installateur se sert, et aucun autre. Les essais les remplacent par un faux site sur ce PC.
 *
 * @param paperFiles domaine des fichiers de Paper : leur adresse vient d'une réponse, elle est donc contrôlée
 * @param mojangFiles pareil pour ceux de Mojang, dont le contrat interdit toute autre source
 */
record Sources(String paper, String paperFiles, String mojang, String mojangFiles, String fabricMeta, String fabricMaven, String neoForge) {
	static final Sources OFFICIAL = new Sources("https://fill.papermc.io/v3", "papermc.io", "https://piston-meta.mojang.com", "mojang.com",
			"https://meta.fabricmc.net/v2", "https://maven.fabricmc.net", "https://maven.neoforged.net");

	/** Renvoie cette adresse, ou échoue si elle mène ailleurs que chez l'éditeur ou n'est pas chiffrée. */
	static String check(String url, String domain) throws ServerException {
		try {
			URI address = URI.create(url);
			String host = String.valueOf(address.getHost()).toLowerCase(Locale.ROOT);
			// L'adresse de ce PC ne sert qu'aux essais, où elle remplace le domaine de l'éditeur.
			boolean safe = "https".equals(address.getScheme()) || domain.equals("127.0.0.1");
			if (safe && (host.equals(domain) || host.endsWith("." + domain))) return url;
		} catch (IllegalArgumentException ignored) {
			// Ce n'est même pas une adresse.
		}
		throw new ServerException(ServerException.Reason.NETWORK, "adresse de téléchargement inattendue, hors de " + domain);
	}
}
