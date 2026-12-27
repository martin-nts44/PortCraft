package portcraft.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import portcraft.core.Account;
import portcraft.core.Accounts;

/** Les fichiers des joueurs dans la copie d'un monde. Jamais dans l'original : tout ce qui est ici réécrit des fichiers. */
final class WorldPlayers {
	/** Minecraft relit le second si le premier est abîmé. */
	private static final List<String> SAVES = List.of(".dat", ".dat_old");
	private static final String OLD = "_old";
	private static final byte DOUBLES = 6;

	private final Path saves;
	private final Path stats;
	private final Path advancements;

	/** @param recent vrai pour un monde rangé comme depuis 26.1 */
	WorldPlayers(Path copy, boolean recent) {
		saves = copy.resolve(recent ? "players/data" : "playerdata");
		stats = copy.resolve(recent ? "players/stats" : "stats");
		advancements = copy.resolve(recent ? "players/advancements" : "advancements");
	}

	/** Celui dont le solo donne les affaires à l'hôte, quel que soit son compte. {@code null} si le monde n'en dit rien. */
	static UUID marked(Map<String, Object> data) {
		Map<String, Object> host = Nbt.map(data, "Player");
		return host != null ? Nbt.uuid(host) : Nbt.uuid(data.get("singleplayer_uuid"));
	}

	/**
	 * Jusqu'à la 1.21.11, le solo garde l'hôte dans level.dat et ne relit que lui ; un serveur ne lit et n'écrit que le fichier du
	 * joueur. Le range donc dans son fichier, que le solo sait lire aussi quand level.dat ne dit rien.
	 *
	 * @param written quand level.dat a été enregistré, pour garder le plus récent des deux. {@code null} si seul le fichier fait foi :
	 *        level.dat ne sert alors que s'il manque
	 */
	void settle(Map<String, Object> data, FileTime written) throws IOException {
		Map<String, Object> host = Nbt.map(data, "Player");
		UUID id = host == null ? null : Nbt.uuid(host);
		if (id == null) return;
		Path file = saves.resolve(id + ".dat");
		// En quittant, le jeu enregistre l'hôte puis level.dat. Un plantage entre les deux laisse un fichier plus récent.
		boolean older = written != null && (!Files.exists(file) || Files.getLastModifiedTime(file).compareTo(written) <= 0);
		if (older || read(id) == null) {
			// Sans sa version, le jeu prendrait ce joueur pour un très vieux et l'abîmerait en le convertissant.
			if (data.get("DataVersion") instanceof Integer version) host.putIfAbsent("DataVersion", version);
			replace(file, Nbt.of(host).bytes(), written);
		}
		data.remove("Player");
	}

	/**
	 * Donne à l'hôte ce que le solo lui montrait, sous l'identifiant que ce serveur lui connaîtra.
	 *
	 * @param marked voir {@link #marked}
	 * @param online faux si le serveur calcule ses identifiants d'après les pseudos
	 */
	void toServer(Worlds.Host host, UUID marked, boolean online) throws IOException {
		// Un monde reçu d'un ami garde la marque de cet ami : l'hôte a peut-être déjà ses propres affaires dedans.
		boolean own = marked == null || marked.equals(host.account()) || marked.equals(host.offline()) || read(host.account()) != null;
		UUID from = marked != null && (!own || marked.equals(host.offline())) ? marked : host.account();
		give(from, online ? host.account() : host.offline(), own);
	}

	/** Donne à un ami ce qu'il avait en solo, sous l'identifiant que ce serveur lui connaîtra. */
	void toServer(Accounts.Played friend, boolean online) throws IOException {
		UUID to = online ? friend.mojang() : Account.invented(friend.name());
		// Jamais vérifié en solo : personne ne sait encore quel est son vrai compte.
		if (to != null) give(friend.account(), to, true);
	}

	/** Un serveur sans vérification des comptes range l'hôte sous un identifiant calculé d'après son pseudo, que le solo ne lit pas. */
	void toSolo(Worlds.Host host) throws IOException {
		give(host.offline(), host.account(), true);
	}

	/**
	 * Copie les affaires d'un identifiant sous un autre, sauf si l'autre en a de plus récentes.
	 *
	 * @param same vrai si les deux sont la même personne. Sinon, rien de ce que l'autre a déjà n'est remplacé, et ni ses statistiques ni
	 *        ses progrès ne sont copiés : le solo ne les donnerait pas non plus
	 */
	private void give(UUID from, UUID to, boolean same) throws IOException {
		if (from.equals(to)) return;
		Nbt player = read(from);
		if (player == null) return;
		Path source = saves.resolve(from + ".dat");
		Path target = saves.resolve(to + ".dat");
		FileTime time = Files.exists(source) ? Files.getLastModifiedTime(source) : null;
		if (Files.exists(target) && (!same || time == null || Files.getLastModifiedTime(target).compareTo(time) >= 0)) return;
		// Le jeu prend cet identifiant dans le fichier, avant celui du compte.
		player.root().put("UUID", new int[] {(int) (to.getMostSignificantBits() >> 32), (int) to.getMostSignificantBits(),
				(int) (to.getLeastSignificantBits() >> 32), (int) to.getLeastSignificantBits()});
		replace(target, player.bytes(), time);
		if (!same) return;
		for (Path folder : List.of(stats, advancements)) {
			Path file = folder.resolve(from + ".json");
			if (Files.isRegularFile(file)) replace(folder.resolve(to + ".json"), Files.readAllBytes(file), Files.getLastModifiedTime(file));
		}
	}

	/**
	 * Un joueur parti d'un monde que la copie n'a pas arriverait aux mêmes coordonnées dans le monde normal, parfois en pleine roche : il
	 * attendra au point d'apparition. Retire aussi l'identifiant de monde qu'ajoutent les serveurs à plugins, qui n'a de sens que chez eux.
	 *
	 * @param exists dit si une dimension, comme {@code minecraft:the_nether}, est dans la copie
	 */
	void bringBack(Map<String, Object> data, Predicate<String> exists, Progress progress) throws IOException {
		for (Path file : Cargo.children(saves)) {
			progress.check();
			String name = file.getFileName().toString();
			if (SAVES.stream().noneMatch(name::endsWith)) continue;
			Nbt player;
			try {
				player = Nbt.read(file);
			} catch (IOException e) {
				// Le jeu saura prendre l'exemplaire de rechange, ou repartir de zéro.
				continue;
			}
			Map<String, Object> root = player.root();
			boolean changed = root.remove("WorldUUIDMost") != null | root.remove("WorldUUIDLeast") != null;
			String dimension = Nbt.text(root, "Dimension");
			if (dimension != null && !exists.test(dimension)) {
				moveToSpawn(root, data, exists);
				changed = true;
			}
			if (!changed) continue;
			FileTime time = Files.getLastModifiedTime(file);
			Files.write(file, player.bytes());
			Files.setLastModifiedTime(file, time);
		}
	}

	private static void moveToSpawn(Map<String, Object> player, Map<String, Object> data, Predicate<String> exists) {
		// Un groupe à part depuis la 1.21.9, qui peut être dans une autre dimension.
		Map<String, Object> spawn = Nbt.map(data, "spawn");
		String dimension = Nbt.text(spawn, "dimension");
		player.put("Dimension", dimension != null && exists.test(dimension) ? dimension : "minecraft:overworld");
		int[] place;
		if (spawn != null && spawn.get("pos") instanceof int[] pos && pos.length == 3) place = pos;
		else if (data.containsKey("SpawnY")) place = new int[] {number(data, "SpawnX"), number(data, "SpawnY"), number(data, "SpawnZ")};
		else return;
		Object there = new Nbt.Listing(DOUBLES, new ArrayList<>(List.of(place[0] + 0.5, (double) place[1], place[2] + 0.5)));
		player.put("Pos", there);
		// Sa monture est enregistrée avec lui, et le ramènerait où elle est.
		Map<String, Object> mount = Nbt.map(Nbt.map(player, "RootVehicle"), "Entity");
		if (mount != null) mount.put("Pos", there);
	}

	private static int number(Map<String, Object> data, String key) {
		return (int) Nbt.number(data, key, 0);
	}

	/** Le joueur tel que Minecraft le relirait, ou {@code null} s'il n'en trouverait rien. */
	private Nbt read(UUID id) {
		for (String end : SAVES) {
			try {
				Path file = saves.resolve(id + end);
				if (Files.isRegularFile(file)) return Nbt.read(file);
			} catch (IOException e) {
				// Abîmé : le suivant.
			}
		}
		return null;
	}

	/** Ce qui est remplacé reste à côté, comme le fait Minecraft. */
	private static void replace(Path file, byte[] content, FileTime time) throws IOException {
		Files.createDirectories(file.getParent());
		if (Files.exists(file)) Files.move(file, file.resolveSibling(file.getFileName() + OLD), StandardCopyOption.REPLACE_EXISTING);
		Files.write(file, content);
		if (time != null) Files.setLastModifiedTime(file, time);
	}
}
