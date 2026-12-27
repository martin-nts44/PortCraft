package portcraft.mods;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import portcraft.server.ModCatalog;
import portcraft.server.ModCatalog.Published;
import portcraft.server.ModJar;
import portcraft.server.Modrinth.Project;
import portcraft.server.Progress;
import portcraft.server.ServerException;
import portcraft.server.ServerException.Reason;

/**
 * Où prendre ce qui manque à ce joueur : jamais chez l'hôte. Ce que l'on montre d'un fichier de Modrinth vient de Modrinth, pour qu'une fiche
 * piégée ne puisse pas lui donner un autre nom. Tout est bloquant : hors du fil du jeu.
 */
public final class ModSources {
	public enum Way {
		/** Le joueur l'a déjà : il suffit de l'activer. */
		HERE,
		/** Exactement le fichier de l'hôte, sur Modrinth. */
		MODRINTH,
		/** La même version sur Modrinth, dans un autre fichier. Son contenu est contrôlé après le téléchargement. */
		MODRINTH_COPY,
		/** La page de CurseForge qui donne exactement ce fichier. */
		CURSEFORGE_FILE,
		/** La page du mod sur CurseForge : le joueur y choisit le fichier. */
		CURSEFORGE_PROJECT,
		/** La recherche de CurseForge. */
		SEARCH,
		/** Portcraft ne sait pas où le trouver : le joueur peut choisir un fichier. */
		BY_HAND
	}

	/** En dessous, un mod est peu connu : le joueur doit demander à son ami. */
	private static final long KNOWN = 1000;

	/**
	 * Une provenance.
	 *
	 * @param wanted le mod chez l'hôte
	 * @param project ce que Modrinth dit du mod, ou {@code null} s'il n'en vient pas ou si Modrinth n'en dit rien
	 * @param page à ouvrir dans le navigateur, ou une chaîne vide
	 * @param declared faux si l'auteur n'annonce pas ce fichier pour cette version du jeu ou pour ce chargeur
	 * @param file {@code null} s'il ne vient pas de Modrinth
	 */
	public record Source(Way way, SheetMod wanted, Project project, String page, boolean declared, Published file) {
		/** Vrai si {@link ModSources#download} suffit. */
		public boolean automatic() {
			return file != null;
		}

		/** Vrai si le joueur doit prendre le fichier lui-même dans son navigateur : voir {@link DownloadWatch}. */
		public boolean browser() {
			return way == Way.CURSEFORGE_FILE || way == Way.CURSEFORGE_PROJECT || way == Way.SEARCH;
		}

		/** Vrai s'il vaut mieux demander à son ami avant d'installer ce mod. */
		public boolean littleKnown() {
			return file != null && (project == null || project.downloads() < KNOWN);
		}
	}

	private ModSources() {
	}

	/**
	 * La meilleure provenance pour chaque différence qui demande un fichier. Les autres, comme un mod en trop, sont absentes de la réponse.
	 * N'interroge Modrinth que s'il le faut, et avec aussi peu de demandes que possible.
	 *
	 * @param loader « fabric », « quilt », « neoforge » ou « forge »
	 */
	public static Map<Finding, Source> find(List<Finding> findings, String loader, String gameVersion, Progress progress) throws ServerException {
		progress.at(Progress.Step.LOOKING, "");
		List<Finding> wanted = new ArrayList<>();
		Map<Finding, Source> found = new LinkedHashMap<>();
		for (Finding finding : findings) {
			if (finding.host() == null || ModPlan.untouchable(finding.id())) continue;
			if (finding.onlyAsleep()) {
				found.put(finding, new Source(Way.HERE, finding.host(), null, "", true, null));
				continue;
			}
			switch (finding.kind()) {
				case MISSING, OTHER_VERSION, ADVISED -> wanted.add(finding);
				default -> {
					// Un mod en trop ou un réglage : aucun fichier n'y changerait rien.
				}
			}
		}
		Map<String, Published> known = ModCatalog.byHash(wanted.stream().map(finding -> finding.host().sha512()).toList(), progress);
		Map<Finding, Published> files = new LinkedHashMap<>();
		Set<Finding> copies = new HashSet<>();
		for (Finding finding : wanted) {
			SheetMod mod = finding.host();
			Published file = known.get(mod.sha512());
			if (file == null || !loads(file, loader)) {
				progress.check();
				List<String> names = new ArrayList<>();
				if (mod.origin() != null && !mod.origin().slug().isEmpty()) names.add(mod.origin().slug());
				names.add(mod.id());
				file = ModCatalog.byName(names, mod.version(), loader, gameVersion);
				if (file != null) copies.add(finding);
			}
			if (file != null) files.put(finding, file);
		}
		Map<String, Project> projects = files.isEmpty() ? Map.of() : ModCatalog.projects(files.values().stream().map(Published::project).toList());
		for (Finding finding : wanted) {
			Published file = files.get(finding);
			if (file == null) {
				found.put(finding, elsewhere(finding.host(), loader, gameVersion));
				continue;
			}
			Project project = projects.get(file.project());
			String page = project != null ? project.page() : "https://modrinth.com/project/" + file.project();
			found.put(finding, new Source(copies.contains(finding) ? Way.MODRINTH_COPY : Way.MODRINTH, finding.host(), project, page,
					file.gameVersions().contains(gameVersion) && file.loadsOn(loader), file));
		}
		return found;
	}

	/** Sur NeoForge, l'hôte peut jouer avec un mod de Fabric, grâce à Sinytra Connector. {@link ModPlan} contrôle que l'ami l'a aussi. */
	private static boolean loads(Published file, String loader) {
		return file.loadsOn(loader) || loader.equals("neoforge") && file.loadsOn("fabric");
	}

	/** Où le joueur peut prendre ce mod lui-même. Ne demande rien au réseau. */
	public static Source elsewhere(SheetMod mod, String loader, String gameVersion) {
		String page = CurseForgePages.file(mod.origin());
		if (page != null) return new Source(Way.CURSEFORGE_FILE, mod, null, page, true, null);
		page = CurseForgePages.project(mod.origin());
		if (page != null) return new Source(Way.CURSEFORGE_PROJECT, mod, null, page, true, null);
		String name = mod.name().isBlank() ? mod.id() : mod.name();
		if (name.isBlank()) return new Source(Way.BY_HAND, mod, null, "", true, null);
		return new Source(Way.SEARCH, mod, null, CurseForgePages.search(name, false, loader, gameVersion), true, null);
	}

	/**
	 * Télécharge ce fichier de Modrinth, puis contrôle qu'il contient bien le mod annoncé : une empreinte peut désigner tout autre chose.
	 *
	 * @param folder {@link ModPlan#waiting} : rien ne va dans {@code mods} avant la fin du jeu
	 */
	public static Path download(Source source, Path folder, Progress progress) throws ServerException {
		if (!source.automatic()) throw new ServerException(Reason.NOT_AVAILABLE, source.wanted.id() + " : à télécharger dans le navigateur");
		ModCatalog.Received received = ModCatalog.download(source.file, folder, progress);
		Path file = received.file();
		boolean good = false;
		for (String loader : List.of("fabric", "quilt", "neoforge", "forge")) {
			ModJar jar = source.file.loadsOn(loader) ? ModJar.read(file, loader) : null;
			good |= jar != null && (source.way == Way.MODRINTH ? jar.has(source.wanted.id()) : jar.has(source.wanted.id(), source.wanted.version()));
		}
		if (good) {
			WaitingFiles.note(file, source.file.sha512());
			return file;
		}
		try {
			// Tout juste reçu, il ne sert à rien. S'il était déjà là, il sert peut-être à un autre changement.
			if (received.fresh()) Files.deleteIfExists(file);
		} catch (IOException e) {
			// Il reste dans le dossier d'attente, sans être employé.
		}
		throw new ServerException(Reason.CHECKSUM_MISMATCH, source.file.file() + " ne contient pas " + source.wanted.id() + " " + source.wanted.version());
	}
}
