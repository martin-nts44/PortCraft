package portcraft.mods;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipFile;

import portcraft.server.Addons;
import portcraft.server.ModContent;
import portcraft.server.SavedServer;
import portcraft.server.ServerException;

/**
 * Prépare la fiche de l'hôte : les mods qui comptent pour un ami, et rien des autres. Calcule les empreintes de leurs fichiers : hors du
 * fil du jeu, et cela peut durer. Un objet ne sert qu'à une fiche.
 */
public final class SheetMaker {
	private static final String FABRIC_API = "fabric-api";
	/** La fiche qu'un mod porte pour chaque chargeur. */
	private static final Map<String, String> FILES = new LinkedHashMap<>();

	static {
		FILES.put("neoforge", "META-INF/neoforge.mods.toml");
		FILES.put("forge", "META-INF/mods.toml");
		FILES.put("fabric", "fabric.mod.json");
	}

	private final String host;
	private final RunningGame game;
	private final HashCache hashes;
	private final List<ModOrigins> origins;
	private final Owners owners;
	/** Ce que chaque mod demande, mods livrés dans son fichier compris. */
	private final Map<String, Set<String>> needs = new HashMap<>();

	/** Les mods retenus. Vrai pour ceux qui sont seulement conseillés. */
	private final Map<String, Boolean> chosen = new TreeMap<>();
	private final Map<String, String> owned = new TreeMap<>();

	/**
	 * @param host pseudo de l'hôte
	 * @param origins ce que le lanceur sait des fichiers
	 */
	public SheetMaker(String host, RunningGame game, HashCache hashes, List<ModOrigins> origins) {
		this.host = host;
		this.game = game;
		this.hashes = hashes;
		this.origins = List.copyOf(origins);
		this.owners = new Owners(game.mods());
		for (LoadedMod mod : game.mods()) needs.computeIfAbsent(owners.root(mod).id(), id -> new TreeSet<>()).addAll(mod.needs());
	}

	/**
	 * Pour le monde solo de ce jeu.
	 *
	 * @param otherProtocols ce que l'hôte sait traduire. Sans effet s'il a des mods à contenu : rien ne traduit ce qu'ils ajoutent
	 */
	public ModSheet world(List<Integer> otherProtocols) throws IOException {
		choose(game.content());
		List<SheetMod> mods = new ArrayList<>();
		for (Map.Entry<String, Boolean> each : chosen.entrySet()) {
			LoadedMod mod = owners.mod(each.getKey());
			mods.add(describe(mod.id(), mod.name(), mod.version(), mod.file(), needs(mod), each.getValue()));
		}
		GameContent content = Channel.compared(game.loader()) ? game.content() : game.content().withChannels(List.of());
		return new ModSheet(ModSheet.Kind.WORLD, host, game.version(), game.protocol(), content.adds() ? List.of() : otherProtocols, game.loader(),
				game.loaderVersion(), mods, owned, content);
	}

	/** Retient les mods qu'il faut à un ami pour jouer avec ce contenu. */
	private void choose(GameContent content) {
		for (Map<String, Names> byNamespace : content.registries().values()) for (String namespace : byNamespace.keySet()) own(namespace, owners.of(namespace));
		for (String namespace : content.demands()) own(namespace, owners.of(namespace));
		for (Extension extension : content.enums()) for (String value : extension.values()) own(value, owners.ofValue(value));
		if (content.adds() && owners.mod(FABRIC_API) != null) chosen.put(owners.mod(FABRIC_API).id(), false);
		follow(false);
		for (Channel channel : content.channels()) {
			LoadedMod owner = channel.optional() && channel.toHost() ? owners.of(channel.namespace()) : null;
			// Un mod à qui les amis peuvent parler sert mieux à deux.
			if (owner == null || owner.display() || owner.id().equals(FABRIC_API) || !wanted(owner)) continue;
			chosen.putIfAbsent(owner.id(), true);
		}
		follow(true);
		// Un canal facultatif aussi peut différer d'une version à l'autre : l'ami doit savoir de quel mod il s'agit.
		if (!Channel.compared(game.loader())) return;
		for (Channel channel : content.channels()) {
			LoadedMod owner = owners.of(channel.namespace());
			if (owner == null) continue;
			owned.put(channel.namespace(), owner.id());
			if (wanted(owner)) chosen.putIfAbsent(owner.id(), false);
		}
	}

	private static boolean wanted(LoadedMod mod) {
		return !Bounds.ignored(mod.id()) && !Bounds.loader(mod.id());
	}

	private void own(String name, LoadedMod owner) {
		if (GameContent.ofGame(name) || owner == null) return;
		owned.put(name, owner.id());
		if (wanted(owner)) chosen.put(owner.id(), false);
	}

	/** Ajoute ce dont les mods retenus ont besoin. */
	private void follow(boolean advised) {
		Deque<String> left = new ArrayDeque<>(chosen.keySet());
		while (!left.isEmpty()) {
			LoadedMod mod = owners.mod(left.remove());
			if (mod == null) continue;
			for (String need : needs(mod)) if (chosen.putIfAbsent(need, advised) == null) left.add(need);
		}
	}

	/** Les autres fichiers à installer avec celui-ci. */
	private List<String> needs(LoadedMod mod) {
		Set<String> found = new TreeSet<>();
		for (String need : needs.getOrDefault(mod.id(), Set.of())) {
			LoadedMod target = owners.mod(need);
			if (target == null) continue;
			LoadedMod root = owners.root(target);
			// Une bibliothèque livrée dans un autre mod l'est d'ordinaire aussi dans celui qui la demande. Fabric API, elle, s'installe à part.
			if (root.id().equals(mod.id()) || !wanted(root) || !target.inside().isEmpty() && !root.id().equals(FABRIC_API)) continue;
			found.add(root.id());
		}
		return List.copyOf(found);
	}

	private SheetMod describe(String id, String name, String version, Path file, List<String> needs, boolean advised) throws IOException {
		String shown = name.isEmpty() ? id : name;
		if (file == null || !Files.isRegularFile(file)) return new SheetMod(id, shown, version, "", 0, "", needs, null, advised);
		HashCache.Hashes found;
		try {
			found = hashes.of(file);
		} catch (InterruptedIOException e) {
			throw e;
		} catch (IOException e) {
			// Sans empreinte, l'ami cherchera ce mod par son nom.
			return new SheetMod(id, shown, version, file.getFileName().toString(), 0, "", needs, null, advised);
		}
		Origin origin = origins.stream().map(each -> each.of(file, found)).filter(each -> each != null).findFirst().orElse(null);
		return new SheetMod(id, shown, version, file.getFileName().toString(), found.size(), found.sha512(), needs, origin, advised);
	}

	// ---- Un serveur séparé ----

	/**
	 * Pour un serveur séparé. Portcraft ne tourne pas dedans : ce qu'ajoutent ses mods se lit dans ce jeu, si l'hôte les y a aussi.
	 *
	 * @param protocol le numéro de protocole du serveur
	 * @param otherProtocols comme pour {@link #world}
	 */
	public ModSheet server(SavedServer server, int protocol, List<Integer> otherProtocols) throws IOException {
		ModSheet.Kind kind = server.kind().plugins() ? ModSheet.Kind.PLUGINS : ModSheet.Kind.SERVER;
		String version = server.gameVersion() == null ? game.version() : server.gameVersion();
		Map<String, Addons.Addon> installed = server.kind().mods() ? installed(server) : Map.of();
		String loader = server.kind().mods() ? loader(server.brand(), installed.values()) : "";
		if (loader.isEmpty()) {
			return new ModSheet(kind, host, version, protocol, otherProtocols, "", "", List.of(), Map.of(), GameContent.PLAIN);
		}
		boolean same = loader.equals(game.loader()) && version.equals(game.version());
		GameContent content = installed.isEmpty() ? GameContent.PLAIN : same ? shared(installed) : GameContent.UNKNOWN;
		if (same) choose(content);
		List<SheetMod> mods = new ArrayList<>();
		for (Map.Entry<String, Addons.Addon> each : installed.entrySet()) {
			LoadedMod mod = same ? owners.mod(each.getKey()) : null;
			Addons.Addon addon = each.getValue();
			// Ce jeu n'a pas ce mod : seul son fichier laisse deviner ce qu'il ajoute.
			Boolean advised = mod == null ? ModContent.addsThings(addon.file()) ? Boolean.TRUE : null : chosen.get(mod.id());
			if (advised == null || Bounds.ignored(addon.id())) continue;
			mods.add(describe(addon.id(), addon.name(), Bounds.clean(addon.version(), Bounds.VERSION), addon.file(), mod == null ? List.of() : needs(mod), advised));
		}
		return new ModSheet(kind, host, version, protocol, mods.isEmpty() ? otherProtocols : List.of(), loader, same ? game.loaderVersion() : "", mods, owned, content);
	}

	/** Une chaîne vide si ce serveur n'a aucun mod. */
	private static String loader(String brand, Collection<Addons.Addon> mods) {
		String name = String.valueOf(brand).toLowerCase(Locale.ROOT);
		// « NeoForge » contient « Forge » : l'ordre compte.
		for (String loader : FILES.keySet()) if (name.contains(loader)) return loader;
		// Un hybride ne dit pas toujours de quel chargeur il vient : ses mods, si.
		String best = "";
		long most = 0;
		for (String loader : FILES.keySet()) {
			long count = mods.stream().filter(mod -> has(mod.file(), FILES.get(loader))).count();
			if (count > most) best = loader;
			most = Math.max(most, count);
		}
		return best;
	}

	private static boolean has(Path jar, String file) {
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			return zip.getEntry(file) != null;
		} catch (IOException e) {
			return false;
		}
	}

	private static Map<String, Addons.Addon> installed(SavedServer server) throws ServerException {
		Map<String, Addons.Addon> installed = new TreeMap<>();
		for (Addons.Addon mod : Addons.list(server.mods())) if (mod.enabled()) installed.putIfAbsent(mod.id(), mod);
		return installed;
	}

	/** Ce qui, dans ce jeu, vient de mods que le serveur a aussi. */
	private GameContent shared(Map<String, Addons.Addon> installed) {
		GameContent all = game.content();
		Map<String, Map<String, Names>> registries = new TreeMap<>();
		all.registries().forEach((registry, byNamespace) -> {
			Map<String, Names> kept = new TreeMap<>();
			byNamespace.forEach((namespace, names) -> {
				LoadedMod owner = owners.of(namespace);
				if (GameContent.ofGame(namespace) || owner == null || !installed.containsKey(owner.id())) return;
				// Une autre version du mod peut avoir d'autres noms : on sait seulement qu'elle en a.
				boolean sameVersion = Bounds.clean(installed.get(owner.id()).version(), Bounds.VERSION).equals(owner.version());
				kept.put(namespace, sameVersion ? names : Names.SOME);
			});
			if (!kept.isEmpty()) registries.put(registry, kept);
		});
		// Un mod du serveur que ce jeu n'a pas peut attendre des canaux dont on ne sait rien.
		boolean complete = all.complete() && installed.keySet().stream().allMatch(id -> owners.mod(id) != null);
		return new GameContent(registries, all.optional(),
				Channel.compared(game.loader()) ? all.channels().stream().filter(channel -> has(installed, owners.of(channel.namespace()))).toList() : List.of(),
				all.enums().stream().map(extension -> new Extension(extension.type(), extension.flow(),
						extension.values().stream().filter(value -> has(installed, owners.ofValue(value))).toList())).filter(extension -> !extension.values().isEmpty()).toList(),
				marks(all.flags(), installed), marks(all.dataMaps(), installed), null, complete);
	}

	private Set<String> marks(Set<String> marks, Map<String, Addons.Addon> installed) {
		Set<String> kept = new TreeSet<>(marks);
		kept.removeIf(mark -> !has(installed, owners.of(GameContent.namespace(mark))));
		return kept;
	}

	private static boolean has(Map<String, Addons.Addon> installed, LoadedMod owner) {
		return owner != null && (Bounds.loader(owner.id()) || installed.containsKey(owner.id()));
	}
}
