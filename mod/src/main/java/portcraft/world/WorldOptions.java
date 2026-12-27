package portcraft.world;

import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonObject;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.storage.LevelResource;
import portcraft.roles.JsonFile;

/**
 * Les réglages d'un monde solo que Minecraft ne garde pas lui-même. Ils sont dans sa sauvegarde, et suivent donc une copie du monde.
 * La difficulté, le mode de jeu et les règles n'y sont pas : le jeu les enregistre déjà, et une commande peut les changer.
 * Le fichier est aussi lu quand le monde devient un serveur : ses noms et leur sens ne changent pas sans augmenter {@link #FORMAT}.
 * Utilisable depuis n'importe quel fil.
 */
public final class WorldOptions {
	public static final int MAX_WELCOME = 120;

	private static final String FILE = "portcraft-reglages.json";
	private static final int FORMAT = 1;

	private static volatile WorldOptions current;

	private final IntegratedServer server;
	private final JsonFile file;
	private volatile Values values = Values.ORIGINAL;
	/** Faux tant que l'hôte n'a rien choisi ici : Portcraft ne touche alors à rien. */
	private volatile boolean chosen;

	/**
	 * @param players joueurs au plus, hôte compris
	 * @param viewDistance celle des amis, en chunks ; 0 pour celle de l'hôte
	 * @param spawnProtection en blocs autour du point d'apparition ; 0 pour aucune
	 * @param idleMinutes avant de renvoyer un ami inactif ; 0 pour jamais
	 * @param welcome vide pour aucun message
	 * @param pvp ne sert que si {@link WorldAccess#PVP_IS_A_RULE} est faux
	 */
	public record Values(int players, int viewDistance, int spawnProtection, int idleMinutes, String welcome, boolean pvp) {
		/** Ce que fait Minecraft tout seul. */
		static final Values ORIGINAL = new Values(8, 0, 0, 0, "", true);

		/** Le fichier peut avoir été modifié à la main. */
		public Values {
			players = Math.clamp(players, 2, 64);
			viewDistance = viewDistance == 0 ? 0 : Math.clamp(viewDistance, 2, 32);
			spawnProtection = Math.clamp(spawnProtection, 0, 1000);
			idleMinutes = Math.clamp(idleMinutes, 0, 1440);
			welcome = welcome.replaceAll("[\\p{C}§]", "").strip();
			if (welcome.length() > MAX_WELCOME) welcome = welcome.substring(0, MAX_WELCOME);
		}

		public Values withPlayers(int count) {
			return new Values(count, viewDistance, spawnProtection, idleMinutes, welcome, pvp);
		}

		public Values withViewDistance(int chunks) {
			return new Values(players, chunks, spawnProtection, idleMinutes, welcome, pvp);
		}

		public Values withSpawnProtection(int blocks) {
			return new Values(players, viewDistance, blocks, idleMinutes, welcome, pvp);
		}

		public Values withIdleMinutes(int minutes) {
			return new Values(players, viewDistance, spawnProtection, minutes, welcome, pvp);
		}

		public Values withWelcome(String message) {
			return new Values(players, viewDistance, spawnProtection, idleMinutes, message, pvp);
		}

		public Values withPvp(boolean allowed) {
			return new Values(players, viewDistance, spawnProtection, idleMinutes, welcome, allowed);
		}
	}

	private WorldOptions(IntegratedServer server) {
		this.server = server;
		file = new JsonFile(server.getWorldPath(LevelResource.ROOT).resolve(FILE));
		file.read(this::parse);
	}

	/** Lus dans la sauvegarde à la première demande, qui vient du serveur quand l'hôte entre dans son monde. */
	public static synchronized WorldOptions of(IntegratedServer server) {
		WorldOptions options = current;
		if (options == null || options.server != server) current = options = new WorldOptions(server);
		return options;
	}

	/** Ceux du monde ouvert, sans rien lire sur le disque : pour ce que le jeu demande à tout moment. */
	static Values now() {
		WorldOptions options = current;
		return options == null ? Values.ORIGINAL : options.values;
	}

	public Values values() {
		return values;
	}

	/** S'applique aussitôt, et s'enregistre sans faire attendre le jeu. */
	public void change(Values wanted) {
		if (wanted.equals(values)) return;
		values = wanted;
		chosen = true;
		server.execute(this::apply);
		CompletableFuture.runAsync(this::write);
	}

	/** Remet ce que le jeu oublie quand le monde se ferme. Sur le fil du serveur. */
	void apply() {
		if (chosen) WorldAccess.allowPvp(server, values.pvp());
	}

	private void parse(JsonObject json) {
		if (json.get("format").getAsInt() != FORMAT) throw new IllegalArgumentException("format inconnu");
		values = new Values(json.get("players").getAsInt(), json.get("viewDistance").getAsInt(), json.get("spawnProtection").getAsInt(),
				json.get("idleMinutes").getAsInt(), json.get("welcome").getAsString(), json.get("pvp").getAsBoolean());
		chosen = true;
	}

	/** Toujours les dernières valeurs : peu importe l'ordre dans lequel deux enregistrements se suivent. */
	private synchronized void write() {
		Values saved = values;
		JsonObject json = new JsonObject();
		json.addProperty("format", FORMAT);
		json.addProperty("players", saved.players());
		json.addProperty("viewDistance", saved.viewDistance());
		json.addProperty("spawnProtection", saved.spawnProtection());
		json.addProperty("idleMinutes", saved.idleMinutes());
		json.addProperty("welcome", saved.welcome());
		json.addProperty("pvp", saved.pvp());
		file.write(json);
	}
}
