package portcraft.mods;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Dit quel mod chargé apporte un contenu, d'après l'espace de noms de ce contenu. */
final class Owners {
	/** Ce qu'un mod range sous le nom de son contenu, du signe le plus sûr au moins sûr : des mods décrivent aussi le contenu des autres. */
	private static final List<String> SIGNS = List.of("assets/%s/blockstates", "assets/%s/lang", "assets/%s", "data/%s");

	private final List<LoadedMod> mods;
	private final Map<String, LoadedMod> byId = new HashMap<>();
	private final Map<String, LoadedMod> known = new HashMap<>();

	Owners(List<LoadedMod> mods) {
		this.mods = mods;
		for (LoadedMod mod : mods) byId.put(mod.id(), mod);
		for (LoadedMod mod : mods) for (String alias : mod.aliases()) byId.putIfAbsent(alias, mod);
	}

	/** Le mod chargé sous cet identifiant, ou {@code null}. */
	LoadedMod mod(String id) {
		return byId.get(id);
	}

	/** Celui dont le fichier est dans le dossier {@code mods} : c'est lui que l'on installe ou retire. */
	LoadedMod root(LoadedMod mod) {
		LoadedMod root = mod;
		// Des fiches abîmées pourraient se contenir l'une l'autre.
		for (int depth = 0; depth < 10 && byId.containsKey(root.inside()); depth++) root = byId.get(root.inside());
		if (root.file() == null) return root;
		// Un même fichier peut contenir plusieurs mods : le premier parle pour tous.
		for (LoadedMod other : mods) if (root.file().equals(other.file())) return other;
		return root;
	}

	/** Le mod à installer pour avoir le contenu de cet espace de noms, ou {@code null} si aucun ne semble l'apporter. */
	LoadedMod of(String namespace) {
		if (!known.containsKey(namespace)) {
			LoadedMod owner = find(namespace);
			known.put(namespace, owner == null ? null : root(owner));
		}
		return known.get(namespace);
	}

	private LoadedMod find(String namespace) {
		if (byId.containsKey(namespace)) return byId.get(namespace);
		if (!Bounds.NAMESPACE.matcher(namespace).matches()) return null;
		for (String sign : SIGNS) {
			String folder = String.format(Locale.ROOT, sign, namespace);
			// Le même choix à chaque fois, quel que soit l'ordre de chargement.
			LoadedMod found = mods.stream().filter(mod -> !Bounds.loader(mod.id()) && has(mod, folder)).min(Comparator.comparing(LoadedMod::id)).orElse(null);
			if (found != null) return found;
		}
		return null;
	}

	private static boolean has(LoadedMod mod, String folder) {
		for (Path root : mod.roots()) if (Files.isDirectory(root.resolve(folder))) return true;
		return false;
	}

	/** NeoForge demande aux mods de faire commencer leurs valeurs d'énumération par leur identifiant : « CREATE_BRASS ». */
	LoadedMod ofValue(String value) {
		String name = value.toLowerCase(Locale.ROOT);
		LoadedMod best = null;
		for (LoadedMod mod : mods) {
			if (name.startsWith(mod.id().toLowerCase(Locale.ROOT) + "_") && (best == null || mod.id().length() > best.id().length())) best = mod;
		}
		return best == null ? null : root(best);
	}
}
