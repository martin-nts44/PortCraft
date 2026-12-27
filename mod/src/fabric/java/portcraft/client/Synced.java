package portcraft.client;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import portcraft.mods.Channel;
import portcraft.mods.GameContent;

/**
 * Ce que ce jeu, avec Fabric, dirait à un ami qui entre. C'est Fabric API qui s'en charge : elle peut manquer ou avoir changé, tout passe donc
 * par la réflexion.
 */
final class Synced {
	/** Ce que Fabric API numérote pour les amis, d'une version à l'autre. Sert quand elle ne répond pas. */
	private static final List<String> USUAL = List.of("sound_event", "fluid", "mob_effect", "block", "entity_type", "item", "potion", "particle_type", "block_entity_type",
			"custom_stat", "cat_variant", "frog_variant", "command_argument_type", "menu", "recipe_serializer", "attribute", "stat_type", "villager_type",
			"villager_profession", "game_event", "number_format_type", "position_source_type", "data_component_type", "data_component_predicate_type",
			"map_decoration_type", "armor_material", "consume_effect_type", "recipe_display", "slot_display", "recipe_book_category", "point_of_interest_type",
			"debug_subscription");
	private static final String ATTRIBUTE = "net.fabricmc.fabric.api.event.registry.RegistryAttribute";

	private Synced() {
	}

	/** Les registres dont le contenu compte pour les amis. */
	static Set<String> registries() {
		Set<String> names = new HashSet<>();
		try {
			Object map = Class.forName("net.fabricmc.fabric.impl.registry.sync.RegistrySyncManager").getMethod("createAndPopulateRegistryMap").invoke(null);
			// Rien : aucun mod n'a rien ajouté.
			if (map != null) for (Object name : ((Map<?, ?>) map).keySet()) names.add(name.toString());
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			if (!(e instanceof ClassNotFoundException)) Sharing.LOGGER.info("Fabric API : registres lus autrement ({})", e.getClass().getSimpleName());
			for (String name : USUAL) names.add("minecraft:" + name);
		}
		return names;
	}

	/** Parmi eux, ceux que les amis peuvent ne pas avoir du tout. */
	static Set<String> optional(Set<String> registries) {
		Set<String> optional = new HashSet<>();
		for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
			String name = LocalGame.nameOf(registry);
			if (!name.startsWith("minecraft:") && registries.contains(name) && isOptional(registry)) optional.add(name);
		}
		return optional;
	}

	private static boolean isOptional(Registry<?> registry) {
		try {
			Class<?> attribute = Class.forName(ATTRIBUTE);
			Object optional = null;
			for (Object each : attribute.getEnumConstants()) if (((Enum<?>) each).name().equals("OPTIONAL")) optional = each;
			// Avant que Fabric API ne pose la question, un registre inconnu ne gênait personne.
			if (optional == null) return true;
			Class<?> holder = Class.forName(ATTRIBUTE + "Holder");
			for (Method method : holder.getMethods()) {
				if (!method.getName().equals("get") || method.getParameterCount() != 1 || !method.getParameterTypes()[0].isInstance(registry)) continue;
				return (boolean) holder.getMethod("hasAttribute", attribute).invoke(method.invoke(null, registry), optional);
			}
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			// Dans le doute, l'ami doit l'avoir.
		}
		return false;
	}

	/** Les canaux des mods. Fabric n'en exige aucun : ils disent seulement quels mods se parlent d'un joueur à l'autre. */
	static GameContent rules(boolean host) {
		List<Channel> channels = new ArrayList<>();
		add(channels, "net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking", "play", "serverbound");
		add(channels, "net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking", "configuration", "serverbound");
		add(channels, "net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking", "play", "clientbound");
		add(channels, "net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking", "configuration", "clientbound");
		return new GameContent(Map.of(), Set.of(), channels, List.of(), Set.of(), Set.of(), null, true);
	}

	private static void add(List<Channel> channels, String type, String phase, String flow) {
		try {
			for (Object id : (Set<?>) Class.forName(type).getMethod("getGlobalReceivers").invoke(null)) channels.add(new Channel(id.toString(), phase, "", flow, true));
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			// Fabric API manque ou a changé : ces mods ne seront pas conseillés, rien de plus.
		}
	}
}
