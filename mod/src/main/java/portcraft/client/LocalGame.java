package portcraft.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;

import net.minecraft.SharedConstants;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.Property;
import portcraft.Platform;
import portcraft.mods.GameContent;
import portcraft.mods.HashCache;
import portcraft.mods.LocalMods;
import portcraft.mods.ModOrigins;
import portcraft.mods.ModSheet;
import portcraft.mods.Names;
import portcraft.mods.RunningGame;
import portcraft.mods.SheetMaker;
import portcraft.server.OtherVersions;
import portcraft.server.Protocols;
import portcraft.server.RunningServer;
import portcraft.server.SavedServer;

/**
 * Ce que contient le jeu en cours, pour le comparer à celui d'un ami. Les registres ne changent plus une fois le jeu démarré : tout se lit
 * hors du fil du jeu, et doit l'être, car les fichiers des mods sont lus aussi.
 */
final class LocalGame {
	/**
	 * La fiche de l'hôte.
	 *
	 * @param bytes vide si elle n'a pas pu être faite : l'ami peut alors essayer d'entrer
	 * @param accepted voir {@link Place#accepted}
	 */
	record Card(byte[] bytes, List<Integer> accepted) {
		static final Card NONE = new Card(new byte[0], List.of());
	}

	private interface Maker {
		ModSheet make(HashCache hashes) throws Exception;
	}

	private LocalGame() {
	}

	// ---- Côté hôte ----

	/**
	 * Pour un monde solo.
	 *
	 * @param host pseudo de l'hôte
	 * @param port celui où le monde est ouvert sur ce PC
	 */
	static Card world(String host, int port) {
		return card(() -> {
			int protocol = SharedConstants.getProtocolVersion();
			boolean translates = !Platform.NEOFORGE && OtherVersions.installedForSolo(Platform.modsDirectory());
			List<Integer> accepted = translates ? OtherVersions.promisedForSolo(Platform.modsDirectory(), Platform.gameVersion(), Protocols.accepted(port, protocol))
					: List.of();
			List<ModOrigins> origins = List.of(ModOrigins.read(Platform.gameDirectory()));
			return hashed(hashes -> new SheetMaker(host, running(true), hashes, origins).world(others(accepted, protocol)));
		});
	}

	/** Pareil, pour un serveur lancé par Portcraft. */
	static Card server(String host, RunningServer running) {
		return card(() -> {
			SavedServer server = running.server();
			int known = Protocols.of(server.gameVersion());
			// Une version que Portcraft ne connaît pas : le partage n'a commencé que si ce jeu peut y entrer.
			int protocol = known == Protocols.UNKNOWN ? SharedConstants.getProtocolVersion() : known;
			List<Integer> accepted = OtherVersions.promised(server, Protocols.accepted(running.port(), known));
			List<ModOrigins> origins = List.of(ModOrigins.read(server.directory()), ModOrigins.read(Platform.gameDirectory()));
			return hashed(hashes -> new SheetMaker(host, running(true), hashes, origins).server(server, protocol, others(accepted, protocol)));
		});
	}

	/** Vrai si des mods de ce jeu ajoutent du contenu : la fiche n'annonce alors aucune autre version, car rien ne le traduit. */
	static boolean addsContent() {
		return content(true).adds();
	}

	/** Pareil pour un serveur, avec les règles de sa fiche. */
	static boolean addsContent(SavedServer server) throws Exception {
		int protocol = SharedConstants.getProtocolVersion();
		return hashed(hashes -> new SheetMaker("", running(true), hashes, List.of()).server(server, protocol, List.of(protocol))).otherProtocols().isEmpty();
	}

	private static List<Integer> others(List<Integer> accepted, int protocol) {
		return accepted.stream().filter(each -> each != protocol).toList();
	}

	private static ModSheet hashed(Maker maker) throws Exception {
		HashCache hashes = HashCache.open(Sharing.directory().resolve("empreintes.json"));
		try {
			return maker.make(hashes);
		} finally {
			hashes.save();
		}
	}

	private static Card card(Callable<ModSheet> maker) {
		long since = System.nanoTime();
		try {
			ModSheet sheet = maker.call();
			byte[] bytes = sheet.write();
			// Une fiche que l'ami refuserait lui fermerait la porte : mieux vaut alors ne rien dire.
			ModSheet.read(bytes);
			Sharing.LOGGER.info("Fiche : prête en {} s, {} mods utiles, {} Ko", Sharing.seconds(since), sheet.mods().size(), bytes.length / 1024);
			return new Card(bytes, IntStream.concat(IntStream.of(sheet.protocol()), sheet.otherProtocols().stream().mapToInt(each -> each)).sorted().boxed().toList());
		} catch (Exception | LinkageError e) {
			// Le message pourrait citer un mod ou un dossier.
			Sharing.LOGGER.warn("Fiche : pas de comparaison possible ({})", e.getClass().getSimpleName());
			return Card.NONE;
		}
	}

	// ---- Côté ami ----

	/**
	 * Les mods de ce joueur, à comparer à la fiche de l'hôte avec {@link portcraft.mods.ModCheck}. Bloquant : hors du fil du jeu. Peut
	 * échouer, même avec une {@link LinkageError}, si le chargeur ne ressemble pas à ce qui est attendu : l'ami entre alors sans
	 * comparaison.
	 */
	static LocalMods mine() {
		return LocalMods.of(running(false), Platform.modsDirectory());
	}

	// ---- Le jeu ----

	private static RunningGame running(boolean host) {
		return new RunningGame(Platform.gameVersion(), SharedConstants.getProtocolVersion(), Platform.loader(), Platform.loaderVersion(), Platform.loadedMods(), content(host));
	}

	private static GameContent content(boolean host) {
		Map<String, Map<String, Names>> registries = new TreeMap<>();
		// L'ami garde tout : on ne sait pas encore ce que l'hôte lui demandera.
		Set<String> synced = host ? Synced.registries() : null;
		for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
			String name = nameOf(registry);
			if (synced != null && !synced.contains(name)) continue;
			List<String> ids = new ArrayList<>();
			for (Object id : registry.keySet()) ids.add(id.toString());
			registries.put(name, GameContent.group(ids));
		}
		GameContent rules = Synced.rules(host);
		return new GameContent(registries, host ? Synced.optional(synced) : Set.of(), rules.channels(), rules.enums(), rules.flags(), rules.dataMaps(), vanillaStates(),
				rules.complete());
	}

	/** Le nom d'un registre, comme « minecraft:block ». */
	@SuppressWarnings({"unchecked", "rawtypes"})
	static String nameOf(Registry<?> registry) {
		return String.valueOf(((Registry) BuiltInRegistries.REGISTRY).getKey(registry));
	}

	/** Les états possibles des blocs du jeu, dans l'ordre où il les numérote. Un mod peut en ajouter. */
	private static Names vanillaStates() {
		Map<String, String> lines = new TreeMap<>();
		int count = 0;
		for (Block block : BuiltInRegistries.BLOCK) {
			String name = String.valueOf(BuiltInRegistries.BLOCK.getKey(block));
			if (!name.startsWith("minecraft:")) continue;
			StringBuilder line = new StringBuilder(name);
			int states = 1;
			for (Property<?> property : block.getStateDefinition().getProperties()) {
				List<String> values = property.getAllValues().map(String::valueOf).toList();
				line.append(' ').append(values);
				states *= values.size();
			}
			lines.put(name, line.toString());
			count += states;
		}
		return Names.digest(count, lines.values());
	}
}
