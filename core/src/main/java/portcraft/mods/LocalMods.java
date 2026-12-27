package portcraft.mods;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

import portcraft.server.Addons;
import portcraft.server.ServerException;

/**
 * Les mods de ce joueur, et ce que son jeu contient.
 *
 * @param mods ceux qui sont chargés, puis ceux qui sont mis de côté
 * @param aliases d'un autre identifiant d'un mod chargé au vrai
 * @param owners comme dans {@link ModSheet}, pour ce que ses propres mods exigent de l'hôte
 */
public record LocalMods(String gameVersion, int protocol, String loader, String loaderVersion, List<LocalMod> mods, Map<String, String> aliases,
		Map<String, String> owners, GameContent content) {
	public LocalMods {
		mods = List.copyOf(mods);
		aliases = Map.copyOf(aliases);
		owners = Map.copyOf(owners);
	}

	/**
	 * Lit aussi les mods mis de côté : hors du fil du jeu.
	 *
	 * @param folder le dossier {@code mods} de ce jeu
	 */
	public static LocalMods of(RunningGame game, Path folder) {
		List<LocalMod> mods = new ArrayList<>();
		Map<String, String> aliases = new HashMap<>();
		for (LoadedMod mod : game.mods()) {
			mods.add(mod.local());
			for (String alias : mod.aliases()) aliases.putIfAbsent(alias, mod.id());
		}
		mods.addAll(aside(folder, game.loader()));
		return new LocalMods(game.version(), game.protocol(), game.loader(), game.loaderVersion(), mods, aliases, demands(game), game.content());
	}

	/** Pour chaque chose que ses mods exigent de l'hôte, le mod à retirer pour s'en passer. */
	private static Map<String, String> demands(RunningGame game) {
		Owners owners = new Owners(game.mods());
		Map<String, String> demands = new HashMap<>();
		for (String namespace : game.content().demands()) {
			LoadedMod owner = owners.of(namespace);
			if (owner != null) demands.put(namespace, owner.id());
		}
		for (Extension extension : game.content().enums()) {
			for (String value : extension.values()) {
				LoadedMod owner = owners.ofValue(value);
				if (owner != null) demands.put(value, owner.id());
			}
		}
		return demands;
	}

	/** Les mods en « .jar.disabled » que ce chargeur saurait charger. */
	private static List<LocalMod> aside(Path folder, String loader) {
		List<LocalMod> aside = new ArrayList<>();
		try {
			for (Addons.Addon mod : Addons.list(folder)) {
				if (mod.enabled() || !fits(mod.file(), loader)) continue;
				aside.add(new LocalMod(mod.id(), mod.name(), Bounds.clean(mod.version(), Bounds.VERSION), mod.file(), false));
			}
		} catch (ServerException e) {
			// Dossier illisible : on proposera de télécharger ce qui s'y trouvait peut-être.
		}
		return aside;
	}

	private static boolean fits(Path file, String loader) {
		try (ZipFile zip = new ZipFile(file.toFile())) {
			return zip.getEntry(loader.equals("fabric") ? "fabric.mod.json" : loader.equals("forge") ? "META-INF/mods.toml" : "META-INF/neoforge.mods.toml") != null;
		} catch (IOException e) {
			return false;
		}
	}

	/** Le mod chargé sous cet identifiant, ou {@code null}. */
	public LocalMod loaded(String id) {
		String real = aliases.getOrDefault(id, id);
		LocalMod found = null;
		for (LocalMod mod : mods) {
			if (!mod.enabled()) continue;
			if (mod.id().equals(id)) return mod;
			if (mod.id().equals(real)) found = mod;
		}
		return found;
	}

	/** Le mod mis de côté qui porte cet identifiant, de préférence dans cette version, ou {@code null}. */
	LocalMod aside(String id, String version) {
		LocalMod found = null;
		for (LocalMod mod : mods) {
			if (mod.enabled() || !mod.id().equals(id)) continue;
			if (mod.version().equals(version)) return mod;
			if (found == null) found = mod;
		}
		return found;
	}
}
