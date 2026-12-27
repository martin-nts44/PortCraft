package portcraft.client;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import net.minecraftforge.network.Channel.VersionTest;
import net.minecraftforge.network.Channel.VersionTest.Status;
import net.minecraftforge.network.NetworkInstance;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.registries.DataPackRegistriesHooks;
import net.minecraftforge.registries.RegistryManager;
import portcraft.mods.Channel;
import portcraft.mods.GameContent;

/**
 * Ce que ce jeu, avec Forge, vérifierait à l'entrée d'un ami. Forge n'en montre qu'une partie, et peut la changer : la moindre surprise
 * fait renoncer à la comparaison.
 */
final class Synced {
	/**
	 * Forge ne met pas ces registres d'accord entre l'hôte et ses amis, alors que leurs numéros passent par le réseau : un numéro inconnu
	 * y coupe la connexion. NeoForge, lui, les compare.
	 */
	private static final List<String> FORGOTTEN = List.of("attribute", "villager_type", "cat_variant", "frog_variant", "number_format_type", "custom_stat",
			"position_source_type", "armor_material", "map_decoration_type");

	private Synced() {
	}

	/** Les registres dont le contenu compte pour les amis. */
	static Set<String> registries() {
		Set<String> names = new HashSet<>();
		RegistryManager.getRegistryNamesForSyncToClient().forEach(name -> names.add(name.toString()));
		for (String name : FORGOTTEN) names.add("minecraft:" + name);
		return names;
	}

	/** Parmi eux, ceux que des mods ont inventés : Forge passe sans rien dire sur un registre que l'ami n'a pas. */
	static Set<String> optional(Set<String> registries) {
		return registries.stream().filter(name -> !name.startsWith("minecraft:")).collect(Collectors.toSet());
	}

	/** Forge ne regarde ni les énumérations étendues, ni les « feature flags » : il n'y a rien à en dire. */
	static GameContent rules(boolean host) {
		try {
			// Des registres remplis par des datapacks. L'ami doit les connaître, sinon son jeu coupe la connexion.
			Set<String> dataPacks = new HashSet<>();
			DataPackRegistriesHooks.getSyncedCustomRegistries().forEach(key -> dataPacks.add(key.location() + " " + key.registry()));
			return new GameContent(Map.of(), Set.of(), channels(host), List.of(), Set.of(), dataPacks, null, true);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			Sharing.LOGGER.info("Forge : conditions d'entrée illisibles ({})", e.getClass().getSimpleName());
			return GameContent.UNKNOWN;
		}
	}

	private static List<Channel> channels(boolean host) throws ReflectiveOperationException {
		Field instances = open(NetworkRegistry.class, "instances");
		Field number = open(NetworkInstance.class, "networkProtocolVersion");
		// Chaque mod décide lui-même de ce qu'il accepte : l'hôte juge le jeu de l'ami, et l'ami celui de l'hôte.
		Field accepted = open(NetworkInstance.class, host ? "clientAcceptedVersions" : "serverAcceptedVersions");
		List<Channel> channels = new ArrayList<>();
		for (Map.Entry<?, ?> each : ((Map<?, ?>) instances.get(null)).entrySet()) {
			VersionTest test = (VersionTest) accepted.get(each.getValue());
			int version = number.getInt(each.getValue());
			// Un ami peut avoir Forge sans ce mod, ou ne pas avoir Forge du tout. Un hôte sans Forge, lui, n'est jamais jugé.
			boolean optional = test.accepts(Status.MISSING, 0) && (!host || test.accepts(Status.VANILLA, -1));
			// Certains mods s'entendent d'une version à l'autre : ModCheck le lit dans ce « + ».
			String tolerant = test.accepts(Status.PRESENT, version + 1) ? "+" : "";
			channels.add(new Channel(each.getKey().toString(), "play", version + tolerant, "", optional));
		}
		return channels;
	}

	private static Field open(Class<?> type, String name) throws NoSuchFieldException {
		Field field = type.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}
}
