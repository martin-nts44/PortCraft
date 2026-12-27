package portcraft.mods;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Ce que contient un jeu en marche, et qui compte pour jouer à deux. C'est plus sûr que la liste des mods : beaucoup ne changent rien
 * pour l'ami, et leur propre description se trompe souvent.
 *
 * @param registries par registre, puis par espace de noms. Chez l'hôte, seulement ce que son jeu numérote pour ses amis ; chez l'ami, tout
 * @param optional les registres que l'ami peut ne pas avoir du tout
 * @param flags les « feature flags » ajoutés par des mods
 * @param dataMaps les tables de données obligatoires, sous la forme « table registre »
 * @param blocks les états des blocs du jeu lui-même, ou {@code null} s'ils sont inconnus
 * @param complete faux si canaux, énumérations, drapeaux ou tables n'ont pas tous pu être lus : on ne peut alors rien conclure de leur absence
 */
public record GameContent(Map<String, Map<String, Names>> registries, Set<String> optional, List<Channel> channels, List<Extension> enums,
		Set<String> flags, Set<String> dataMaps, Names blocks, boolean complete) {
	/** Un jeu sans mod, ou un serveur à plugins. */
	public static final GameContent PLAIN = new GameContent(Map.of(), Set.of(), List.of(), List.of(), Set.of(), Set.of(), null, true);
	/** On n'en sait rien. */
	public static final GameContent UNKNOWN = new GameContent(Map.of(), Set.of(), List.of(), List.of(), Set.of(), Set.of(), null, false);

	/** Les espaces de noms du jeu : tout le monde a leur contenu. */
	private static final Set<String> GAME = Set.of("minecraft", "brigadier");

	public GameContent {
		registries = Map.copyOf(registries);
		optional = Set.copyOf(optional);
		channels = List.copyOf(channels);
		enums = List.copyOf(enums);
		flags = Set.copyOf(flags);
		dataMaps = Set.copyOf(dataMaps);
	}

	/** Range par espace de noms des identifiants comme « lootr:lootr_chest ». */
	public static Map<String, Names> group(Collection<String> ids) {
		Map<String, Set<String>> byNamespace = new HashMap<>();
		for (String id : ids) byNamespace.computeIfAbsent(namespace(id), key -> new TreeSet<>()).add(id.substring(id.indexOf(':') + 1));
		Map<String, Names> groups = new TreeMap<>();
		byNamespace.forEach((namespace, names) -> groups.put(namespace, Names.of(names)));
		return groups;
	}

	static String namespace(String id) {
		int colon = id.indexOf(':');
		return colon < 0 ? "minecraft" : id.substring(0, colon);
	}

	static boolean ofGame(String namespace) {
		return GAME.contains(namespace);
	}

	/** Les noms de ce groupe, ou un groupe vide. */
	Names names(String registry, String namespace) {
		return registries.getOrDefault(registry, Map.of()).getOrDefault(namespace, Names.NONE);
	}

	/** Vrai si des mods ajoutent du contenu que l'ami doit connaître. */
	public boolean adds() {
		return registries.entrySet().stream()
				.anyMatch(registry -> !optional.contains(registry.getKey()) && !registry.getValue().keySet().stream().allMatch(GameContent::ofGame));
	}

	/** Les espaces de noms de ce que des mods exigent de l'autre joueur : canaux non facultatifs, drapeaux et tables. */
	Set<String> demands() {
		Set<String> names = new TreeSet<>();
		for (Channel channel : channels) if (!channel.optional()) names.add(channel.namespace());
		for (String flag : flags) names.add(namespace(flag));
		for (String map : dataMaps) names.add(namespace(map));
		return names;
	}

	GameContent withRegistries(Map<String, Map<String, Names>> chosen) {
		return new GameContent(chosen, optional, channels, enums, flags, dataMaps, blocks, complete);
	}

	GameContent withChannels(List<Channel> chosen) {
		return new GameContent(registries, optional, chosen, enums, flags, dataMaps, blocks, complete);
	}
}
