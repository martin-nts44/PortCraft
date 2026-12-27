package portcraft.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Sous quel identifiant chaque ami joue dans un monde. Minecraft range les affaires d'un joueur sous son identifiant, et lui en donne un
 * autre dès qu'il ne peut plus vérifier son compte, ou le peut de nouveau : l'ami reviendrait alors les mains vides.
 * Ne fait que décider : les fichiers du jeu ne sont ni lus ni écrits ici.
 */
public final class Accounts {
	/** Le fichier qui les garde, dans la sauvegarde du monde. */
	public static final String FILE = "portcraft-comptes.json";

	private static final int FORMAT = 1;
	/** Pseudos retenus pour une même installation : plusieurs personnes peuvent partager un PC. */
	static final int MAX_NAMES = 8;

	/**
	 * @param key la clé de l'installation de cet ami, voir {@link Guest#id()}
	 * @param account l'identifiant sous lequel il joue ici
	 * @param mojang celui de son compte Microsoft, ou {@code null} tant qu'il n'a jamais été vérifié ici
	 */
	public record Played(String key, String name, UUID account, UUID mojang) {
	}

	/** Du plus ancien au plus récent. */
	private final List<Played> all = new ArrayList<>();

	public List<Played> all() {
		return List.copyOf(all);
	}

	/** Reprend ce que {@link #json} avait donné. Une exception si ce n'en est pas. */
	public static Accounts of(JsonObject json) {
		if (json.get("format").getAsInt() != FORMAT) throw new IllegalArgumentException("format inconnu");
		Accounts accounts = new Accounts();
		for (JsonElement player : json.getAsJsonArray("players")) {
			JsonObject content = player.getAsJsonObject();
			accounts.all.add(new Played(content.get("key").getAsString(), content.get("name").getAsString(), id(content, "account"),
					content.has("mojang") ? id(content, "mojang") : null));
		}
		return accounts;
	}

	private static UUID id(JsonObject content, String name) {
		return UUID.fromString(content.get(name).getAsString());
	}

	public JsonObject json() {
		JsonArray players = new JsonArray();
		for (Played played : all) {
			JsonObject content = new JsonObject();
			content.addProperty("key", played.key);
			content.addProperty("name", played.name);
			content.addProperty("account", played.account.toString());
			if (played.mojang != null) content.addProperty("mojang", played.mojang.toString());
			players.add(content);
		}
		JsonObject json = new JsonObject();
		json.addProperty("format", FORMAT);
		json.add("players", players);
		return json;
	}

	/**
	 * L'identifiant à donner à un ami qui arrive.
	 *
	 * @param given celui que le jeu vient de lui trouver
	 * @param playTime combien de temps on a joué ici sous un identifiant, ou un nombre négatif s'il n'y a rien laissé
	 */
	public UUID choose(String key, String name, UUID given, ToLongFunction<UUID> playTime) {
		Played own = own(key, name);
		if (Account.offline(given)) return own == null ? given : own.account;
		Played verified = first(played -> given.equals(played.mojang));
		if (verified != null) return verified.account;
		// Vérifié ici pour la première fois. Ce pseudo est bien le sien : il a pu venir quand l'hôte jouait hors ligne.
		UUID before = own != null && own.mojang == null ? own.account : Account.invented(name);
		if (first(played -> played.mojang != null && played.account.equals(before)) != null) return given;
		// S'il a joué sous les deux, l'inventaire de plusieurs mois compte plus que celui d'un soir de panne.
		return playTime.applyAsLong(before) > playTime.applyAsLong(given) ? before : given;
	}

	/**
	 * Vrai si cet ami non vérifié prendrait les affaires de quelqu'un dont le compte, lui, a été vérifié ici. N'importe qui peut
	 * s'annoncer sous ce pseudo.
	 */
	public boolean reserved(String key, String name, UUID given) {
		return Account.offline(given) && own(key, name) == null && first(played -> played.mojang != null && played.account.equals(given)) != null;
	}

	/** Retient sous quel identifiant, donné par {@link #choose}, cet ami vient d'entrer. Renvoie vrai s'il y a quelque chose à enregistrer. */
	public boolean arrived(String key, String name, UUID given, UUID account) {
		boolean verified = !Account.offline(given);
		Played own = own(key, name);
		Played now = new Played(key, name, account, verified ? given : own == null ? null : own.mojang);
		if (now.equals(own)) return false;
		all.remove(own);
		// Les autres installations qui jouaient sous ce pseudo sans jamais être vérifiées n'y ont plus droit.
		if (verified) all.removeIf(played -> played.mojang == null && played.account.equals(account));
		all.add(now);
		if (all.stream().filter(played -> played.key.equals(key)).count() > MAX_NAMES) {
			Played oldest = first(played -> played.key.equals(key) && played.mojang == null && played != now);
			all.remove(oldest != null ? oldest : first(played -> played.key.equals(key)));
		}
		return true;
	}

	/** Oublie cette installation, que l'hôte traite désormais comme nouvelle. Ses affaires restent dans le monde. */
	public boolean forget(String key) {
		return all.removeIf(played -> played.key.equals(key));
	}

	private Played own(String key, String name) {
		return first(played -> played.key.equals(key) && played.name.equals(name));
	}

	private Played first(Predicate<Played> wanted) {
		return all.stream().filter(wanted).findFirst().orElse(null);
	}
}
