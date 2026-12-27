package portcraft.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.minecraft.world.flag.FeatureFlags;
import net.neoforged.neoforge.network.configuration.CheckExtensibleEnums;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.network.registration.PayloadRegistration;
import net.neoforged.neoforge.registries.RegistryManager;
import portcraft.mods.Channel;
import portcraft.mods.Extension;
import portcraft.mods.GameContent;

/**
 * Ce que ce jeu, avec NeoForge, vérifierait à l'entrée d'un ami. NeoForge n'en montre qu'une partie, et peut la changer : la moindre surprise
 * fait renoncer à la comparaison. Par réflexion plutôt que par mixin, qui empêcherait alors le jeu de démarrer.
 */
final class Synced {
	private Synced() {
	}

	/** Les registres dont le contenu compte pour les amis. */
	static Set<String> registries() {
		Set<String> names = new HashSet<>();
		RegistryManager.getRegistryNamesForSyncToClient().forEach(name -> names.add(name.toString()));
		return names;
	}

	/** NeoForge n'en dispense personne. */
	static Set<String> optional(Set<String> registries) {
		return Set.of();
	}

	static GameContent rules(boolean host) {
		try {
			return new GameContent(Map.of(), Set.of(), channels(), enums(), flags(), dataMaps(), null, true);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			Sharing.LOGGER.info("NeoForge : conditions d'entrée illisibles ({})", e.getClass().getSimpleName());
			return GameContent.UNKNOWN;
		}
	}

	private static List<Channel> channels() throws ReflectiveOperationException {
		Field field = NetworkRegistry.class.getDeclaredField("PAYLOAD_REGISTRATIONS");
		field.setAccessible(true);
		List<Channel> channels = new ArrayList<>();
		for (Map.Entry<?, ?> phase : ((Map<?, ?>) field.get(null)).entrySet()) {
			for (Object each : ((Map<?, ?>) phase.getValue()).values()) {
				PayloadRegistration<?> channel = (PayloadRegistration<?>) each;
				channels.add(new Channel(channel.id().toString(), lower(phase.getKey()), channel.version(), channel.flow().map(Synced::lower).orElse(""), channel.optional()));
			}
		}
		return channels;
	}

	private static String lower(Object value) {
		return ((Enum<?>) value).name().toLowerCase(Locale.ROOT);
	}

	private static List<Extension> enums() throws ReflectiveOperationException {
		Method method = CheckExtensibleEnums.class.getDeclaredMethod("getEnumEntries");
		method.setAccessible(true);
		List<Extension> enums = new ArrayList<>();
		for (Object each : ((Map<?, ?>) method.invoke(null)).values()) {
			CheckExtensibleEnums.EnumEntry entry = (CheckExtensibleEnums.EnumEntry) each;
			if (!entry.isExtended()) continue;
			String flow = entry.isClientbound() && entry.isServerbound() ? "" : entry.isClientbound() ? "clientbound" : "serverbound";
			enums.add(new Extension(entry.className(), flow, entry.data().orElseThrow().entries()));
		}
		return enums;
	}

	private static Set<String> flags() {
		Set<String> flags = new HashSet<>();
		FeatureFlags.REGISTRY.getAllFlags().forEach((name, flag) -> {
			if (flag.isModded()) flags.add(name.toString());
		});
		return flags;
	}

	private static Set<String> dataMaps() {
		Set<String> maps = new HashSet<>();
		RegistryManager.getDataMaps().forEach((registry, byName) -> byName.values().forEach(map -> {
			if (map.mandatorySync()) maps.add(map.id() + " " + registry.location());
		}));
		return maps;
	}
}
