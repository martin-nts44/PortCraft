package portcraft.server;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** Dit quels mods apportent les blocs, objets et créatures que le jeu a chargés : un serveur qui ne les a pas les efface du monde. */
public final class ModContent {
	/** Un mod en contient souvent d'autres, qui en contiennent parfois encore. */
	private static final int DEPTH = 3;
	/** Tout bloc et tout objet a une apparence. */
	private static final Pattern THINGS = Pattern.compile("assets/[^/]+/(?:blockstates|items|models/item)/.");

	private ModContent() {
	}

	/**
	 * Les fichiers qui apportent chacun de ces contenus. Une entrée manque si aucun ne semble l'apporter. Bloquant.
	 *
	 * @param names les noms sous lesquels les mods rangent leur contenu, comme « create »
	 */
	public static Map<String, Set<Path>> owners(Collection<Path> mods, Collection<String> names, Progress progress) throws ServerException {
		Map<String, Set<Path>> byName = new TreeMap<>();
		Map<String, Set<Path>> byFiles = new TreeMap<>();
		if (names.isEmpty()) return byName;
		for (Path file : mods) {
			progress.check();
			Set<String> own = JarInfo.mod(file).names();
			for (String name : names) if (own.contains(name)) byName.computeIfAbsent(name, key -> new HashSet<>()).add(file);
			for (String name : described(file)) if (names.contains(name)) byFiles.computeIfAbsent(name, key -> new HashSet<>()).add(file);
		}
		// Des mods décrivent aussi un peu du contenu des autres, pour s'accorder avec eux : celui qui porte le nom passe avant.
		byFiles.forEach(byName::putIfAbsent);
		return byName;
	}

	/** Les contenus qu'aucun des mods copiés n'apporte. */
	public static List<String> missing(Collection<String> names, Map<String, Set<Path>> owners, Collection<Path> copied) {
		return names.stream().filter(name -> Collections.disjoint(owners.getOrDefault(name, Set.of()), copied)).toList();
	}

	/** Les mods de ce dossier qui ajoutent des blocs ou des objets, et que ce jeu n'a pas : ils manqueraient à un monde ouvert ici. Bloquant. */
	public static List<String> absent(Path folder, Predicate<String> loaded, Progress progress) throws ServerException {
		List<String> names = new ArrayList<>();
		for (Addons.Addon mod : Addons.list(folder)) {
			progress.check();
			if (mod.enabled() && !loaded.test(mod.id()) && addsThings(mod.file())) names.add(mod.name());
		}
		return names;
	}

	/** Vrai si ce mod, ou un mod qu'il contient, donne une apparence à des blocs ou à des objets. */
	public static boolean addsThings(Path file) {
		return any(file, entry -> THINGS.matcher(entry).lookingAt());
	}

	private static Set<String> described(Path file) {
		Set<String> found = new HashSet<>();
		// Illisible : ce qu'il apporte sera signalé comme manquant, ce qui est vrai pour le serveur aussi.
		any(file, entry -> {
			look(entry, found);
			return false;
		});
		return found;
	}

	/** Montre tour à tour les noms des fichiers de ce mod et des mods qu'il contient, jusqu'à en trouver un qui convient. */
	private static boolean any(Path file, Predicate<String> wanted) {
		try (ZipFile zip = new ZipFile(file.toFile())) {
			List<? extends ZipEntry> entries = Collections.list(zip.entries());
			// Le mod lui-même d'abord : déplier les autres est bien plus long.
			for (ZipEntry entry : entries) if (wanted.test(entry.getName())) return true;
			for (ZipEntry entry : entries) {
				if (!isMod(entry.getName())) continue;
				try (InputStream in = zip.getInputStream(entry)) {
					if (any(in, wanted, DEPTH - 1)) return true;
				}
			}
		} catch (IOException | IllegalArgumentException e) {
			// Abîmé : on s'en tient à ce qui a pu être lu.
		}
		return false;
	}

	private static boolean any(InputStream mod, Predicate<String> wanted, int depth) throws IOException {
		ZipInputStream zip = new ZipInputStream(mod);
		for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
			if (wanted.test(entry.getName()) || depth > 0 && isMod(entry.getName()) && any(zip, wanted, depth - 1)) return true;
		}
		return false;
	}

	private static boolean isMod(String entry) {
		return entry.endsWith(".jar") && (entry.startsWith("META-INF/jars/") || entry.startsWith("META-INF/jarjar/"));
	}

	/** Tout contenu a un nom à afficher, et tout bloc une apparence, rangés sous le nom de son mod. */
	private static void look(String entry, Set<String> found) {
		if (!entry.startsWith("assets/")) return;
		String[] parts = entry.split("/", 4);
		if (parts.length == 4 && (parts[2].equals("lang") || parts[2].equals("blockstates"))) found.add(parts[1]);
	}
}
