package portcraft.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Choisit, parmi les mods du joueur, ceux dont son serveur a besoin. Bloquant : hors du fil du jeu. */
public final class ModCopy {
	/** De quoi laisser le serveur écrire son monde après la copie. */
	private static final long SPARE_ROOM = 256L * 1024 * 1024;

	/**
	 * Un mod du joueur.
	 *
	 * @param needed vrai s'il doit aller sur le serveur, faux s'il ne sert qu'à l'affichage du joueur
	 * @param sure faux si rien ne permet de le savoir : le joueur peut corriger
	 */
	public record Candidate(Path file, String id, String name, boolean needed, boolean sure) {
	}

	/** Un mod dont on décide encore. */
	private static final class Mod {
		final Path file;
		final JarInfo info;
		boolean needed = true;
		boolean sure;
		/** Vrai si le serveur refuserait de le charger, quoi qu'en dise le catalogue. */
		boolean refused;

		Mod(Path file, JarInfo info) {
			this.file = file;
			this.info = info;
		}

		void set(boolean needed, boolean sure) {
			this.needed = needed;
			this.sure = sure;
		}
	}

	private ModCopy() {
	}

	/** Les mods actifs de ce dossier, par ordre alphabétique, sans Portcraft lui-même. Sans réseau, se contente de ce que disent les fichiers. */
	public static List<Candidate> sort(Path mods, Progress progress) throws ServerException {
		progress.at(Progress.Step.LOOKING, "");
		List<Mod> all = new ArrayList<>();
		for (Path file : JarInfo.jars(mods, false)) {
			progress.check();
			JarInfo info = JarInfo.mod(file);
			// Portcraft est fait pour le jeu : un serveur n'en a jamais besoin.
			if (!info.id().matches("(?i)portcraft([_-].*)?")) all.add(new Mod(file, info));
		}
		List<Mod> unknown = new ArrayList<>();
		for (Mod mod : all) if (!decidedByFile(mod)) unknown.add(mod);
		askCatalogue(unknown, progress);
		followNeeds(all);
		return all.stream().map(ModCopy::candidate).sorted(Comparator.comparing(Candidate::name, String.CASE_INSENSITIVE_ORDER)).toList();
	}

	private static Candidate candidate(Mod mod) {
		String file = JarInfo.clean(mod.file.getFileName().toString(), JarInfo.MAX_NAME);
		String name = !mod.info.name().isEmpty() ? mod.info.name() : !mod.info.id().isEmpty() ? mod.info.id() : file;
		return new Candidate(mod.file, mod.info.id(), name, mod.needed, mod.sure);
	}

	/** Le mod sait mieux que personne où il sert, quand il le dit. */
	private static boolean decidedByFile(Mod mod) {
		if (mod.info.side() == JarInfo.Side.CLIENT) {
			mod.set(false, true);
			mod.refused = true;
		} else if (mod.info.side() == JarInfo.Side.SERVER) mod.set(true, true);
		// Un vrai mod peut aussi se dire bibliothèque, pour démarrer plus tôt que les autres : sa fiche compte alors davantage.
		else if (mod.info.library() && mod.info.side() == JarInfo.Side.ANY) mod.set(true, true);
		else {
			mod.set(mod.info.side() != JarInfo.Side.MAYBE_CLIENT, false);
			return false;
		}
		return true;
	}

	private static void askCatalogue(List<Mod> mods, Progress progress) throws ServerException {
		Map<String, Mod> hashes = new LinkedHashMap<>();
		for (int i = 0; i < mods.size(); i++) {
			progress.check();
			progress.part((double) i / mods.size());
			try {
				hashes.put(Web.hash(mods.get(i).file, "SHA-512"), mods.get(i));
			} catch (IOException e) {
				// Illisible pour l'instant : il reste à décider par le joueur.
			}
		}
		Map<String, Modrinth.Version> known = new HashMap<>();
		try {
			Modrinth.identify(hashes.keySet(), known);
		} catch (ServerException e) {
			// Sans réponse, on garde ce que disent les fichiers. Ce qui est déjà arrivé sert quand même.
			progress.check();
		}
		known.forEach((hash, version) -> {
			Mod mod = hashes.get(hash);
			if (mod == null) return;
			switch (version.environment()) {
				case "client_only", "singleplayer_only" -> mod.set(false, true);
				// Utile au serveur sans lui être nécessaire : le joueur choisit.
				case "client_only_server_optional" -> mod.set(false, false);
				case "client_and_server", "client_or_server", "client_or_server_prefers_both", "server_only", "dedicated_server_only",
						"server_only_client_optional" -> mod.set(true, true);
				default -> {
					// L'auteur n'a rien dit.
				}
			}
		});
	}

	/** Un seul mod auquel il en manque un autre suffit à empêcher tout le serveur de démarrer. */
	private static void followNeeds(List<Mod> all) {
		Map<String, Mod> byName = new HashMap<>();
		for (Mod mod : all) for (String name : mod.info.names()) byName.putIfAbsent(name, mod);
		boolean changed;
		do {
			changed = false;
			for (Mod mod : all) {
				// Dans le doute, ce qui complète un mod d'affichage en est un aussi.
				if (!mod.needed || mod.sure || mod.info.depends().stream().map(name -> byName.get(JarInfo.lower(name))).allMatch(other -> other == null || other.needed)) continue;
				mod.set(false, false);
				changed = true;
			}
		} while (changed);
		do {
			changed = false;
			for (Mod mod : all) {
				if (!mod.needed) continue;
				for (String name : mod.info.depends()) {
					Mod other = byName.get(JarInfo.lower(name));
					if (other == null || other.needed) continue;
					if (other.refused) {
						mod.set(false, true);
						mod.refused = true;
					} else {
						other.set(true, false);
					}
					changed = true;
					if (!mod.needed) break;
				}
			}
		} while (changed);
	}

	/** Copie ceux-là dans le dossier de mods du serveur : tous, ou aucun. Ce qu'ils remplacent va dans « portcraft-corbeille ». */
	public static void copy(List<Path> files, SavedServer server, Progress progress) throws ServerException {
		if (!server.kind().mods()) throw new ServerException(ServerException.Reason.NOT_AVAILABLE, "ce serveur ne charge pas de mods");
		progress.at(Progress.Step.COPYING, "");
		Map<Path, JarInfo> there = new LinkedHashMap<>();
		for (Path file : JarInfo.jars(server.mods(), true)) there.put(file, JarInfo.mod(file));
		Set<Path> replaced = new LinkedHashSet<>();
		try (Placement placement = new Placement(server.mods())) {
			long total = 0;
			for (Path file : files) total += Files.size(file);
			if (Files.getFileStore(server.directory()).getUsableSpace() < total + SPARE_ROOM) {
				throw new ServerException(ServerException.Reason.DISK_FULL, server.name());
			}
			long done = 0;
			for (Path file : files) {
				progress.check();
				String name = file.getFileName().toString();
				progress.at(Progress.Step.COPYING, name);
				progress.part((double) done / Math.max(1, total));
				done += Files.size(file);
				Path target = server.mods().resolve(name);
				if (Files.exists(target) && Files.mismatch(file, target) < 0) continue;
				Files.copy(file, placement.add(name));
				JarInfo info = JarInfo.mod(file);
				// Deux versions du même mod empêcheraient le serveur de démarrer.
				there.forEach((old, its) -> {
					if (old.getFileName().toString().equalsIgnoreCase(name) || its.same(info)) replaced.add(old);
				});
			}
			progress.check();
			placement.commit(replaced);
		} catch (ServerException e) {
			throw e;
		} catch (IOException e) {
			throw new ServerException(ServerException.Reason.FILES, e.toString(), e);
		}
	}
}
