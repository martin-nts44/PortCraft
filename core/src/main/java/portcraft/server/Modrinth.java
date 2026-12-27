package portcraft.server;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/** Le catalogue de plugins et de mods de Modrinth. Tout est bloquant : hors du fil du jeu. */
public final class Modrinth {
	/** Un projet du catalogue. L'auteur est vide et les téléchargements sont à zéro quand le catalogue n'a pas répondu. */
	public record Project(String id, String slug, String title, String description, String author, String license, long downloads) {
		public String page() {
			return "https://modrinth.com/project/" + slug;
		}
	}

	/** Une page de résultats. */
	public record Results(List<Project> projects, int total) {
	}

	/**
	 * Ce qui a été installé.
	 *
	 * @param files le projet demandé d'abord, puis ce dont il avait besoin et qui manquait
	 * @param declared faux si un auteur n'annonce son fichier que pour la version du jeu juste avant : il marche sans doute, sans promesse
	 * @param stable faux si un fichier n'existe qu'en version d'essai
	 * @param missing les plugins indispensables que Portcraft n'a pas trouvés : le joueur doit les ajouter lui-même
	 */
	public record Installed(List<Path> files, boolean declared, boolean stable, List<String> missing) {
	}

	/** Les versions du jeu que connaissent les tableaux de Portcraft. */
	static final List<String> VERSIONS = List.of("1.21", "1.21.1", "1.21.2", "1.21.3", "1.21.4", "1.21.5", "1.21.6", "1.21.7", "1.21.8", "1.21.9",
			"1.21.10", "1.21.11", "26.1", "26.1.1", "26.1.2", "26.2", "26.3", "26.4", "26.4.1");

	private static final String FABRIC_API = "P7dR8mSH";
	/** Fabric API est faite de morceaux, et chaque mod demande ceux qu'il emploie. */
	private static final Pattern FABRIC_API_PART = Pattern.compile("fabric|fabric-api|fabric-api-base|fabric-(?!permissions-api)[a-z0-9-]+-v\\d+");
	/**
	 * Ce que les auteurs oublient souvent de déclarer au catalogue, d'après le nom écrit dans le fichier. Rien d'incertain ici : un nom de
	 * plugin ne suffit pas à retrouver son projet.
	 */
	private static final Map<String, String> KNOWN = Map.of("worldedit", "1u6JkXh5", "viaversion", "P1OZGk5p", "essentials", "hXiIvTyT",
			"luckperms", LuckPerms.PROJECT, "fabric-api", FABRIC_API);

	private static final int MAX_TEXT = 100;
	private static final int MAX_DESCRIPTION = 300;
	private static final int MAX_PAGE = 100;
	private static final long MAX_FILE = 200L * 1024 * 1024;
	private static final int MAX_DEPTH = 5;
	private static final int MAX_PROJECTS = 20;
	/** Empreintes par demande. */
	private static final int BATCH = 100;
	/** Un identifiant ou un nom court, sans rien qui change le sens d'une adresse. */
	private static final Pattern ID = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_!$()+.,'@-]{0,63}");

	/** Changés seulement par les essais. */
	static volatile String api = "https://api.modrinth.com/v2";
	static volatile String storage = "https://cdn.modrinth.com/";

	private static final List<Pick> PICKS = picks();

	private Modrinth() {
	}

	/**
	 * Les plugins qui marchent sur un serveur de ce type et de cette version. Texte vide : les plus téléchargés.
	 * Un serveur à mods doit être donné en entier, voir {@link #search(String, SavedServer, int, int)}.
	 */
	public static Results search(String text, ServerKind kind, String gameVersion, int offset, int limit) throws ServerException {
		return search(text, Target.of(kind, "", gameVersion), offset, limit);
	}

	/** Ce qui marche sur ce serveur : des plugins s'il en charge, sinon des mods. Texte vide : les plus téléchargés. */
	public static Results search(String text, SavedServer server, int offset, int limit) throws ServerException {
		return search(text, Target.of(server), offset, limit);
	}

	private static Results search(String text, Target target, int offset, int limit) throws ServerException {
		// Un plugin annoncé pour la version d'avant marche presque toujours ; un mod, rarement.
		return find(JarInfo.clean(text, MAX_TEXT), target.facets(target.plugins ? target.versions : target.versions.subList(0, 1)), offset, limit);
	}

	static Results find(String text, JsonArray facets, int offset, int limit) throws ServerException {
		JsonObject answer = object(Web.json(api + "/search?query=" + encode(text) + "&facets=" + encode(facets.toString()) + "&index="
				+ (text.isEmpty() ? "downloads" : "relevance") + "&offset=" + Math.max(0, offset) + "&limit=" + Math.clamp(limit, 1, MAX_PAGE)));
		if (!answer.has("hits")) throw unexpected();
		List<Project> projects = new ArrayList<>();
		for (JsonObject hit : objects(answer, "hits")) {
			String id = JarInfo.text(hit, "project_id");
			String slug = JarInfo.text(hit, "slug");
			if (!ID.matcher(id).matches()) continue;
			String title = JarInfo.clean(JarInfo.text(hit, "title"), JarInfo.MAX_NAME);
			projects.add(new Project(id, ID.matcher(slug).matches() ? slug : id, title.isEmpty() ? id : title,
					JarInfo.clean(JarInfo.text(hit, "description"), MAX_DESCRIPTION), JarInfo.clean(JarInfo.text(hit, "author"), JarInfo.MAX_NAME),
					JarInfo.clean(JarInfo.text(hit, "license"), JarInfo.MAX_NAME), Math.max(0, number(hit, "downloads"))));
		}
		return new Results(List.copyOf(projects), Math.clamp(number(answer, "total_hits"), 0, Integer.MAX_VALUE));
	}

	/**
	 * Des plugins utiles à une partie entre amis, choisis d'avance et présents pour cette version. Les montrer avec {@link #phrase}.
	 * Un serveur à mods doit être donné en entier, voir {@link #suggestions(SavedServer)}.
	 */
	public static List<Project> suggestions(ServerKind kind, String gameVersion) throws ServerException {
		return suggestions(kind, Target.of(kind, "", gameVersion), false);
	}

	/** Des plugins ou des mods utiles à une partie entre amis, choisis d'avance et présents pour ce serveur. */
	public static List<Project> suggestions(SavedServer server) throws ServerException {
		boolean uncheckedAccounts;
		try {
			uncheckedAccounts = "false".equalsIgnoreCase(ServerProperties.load(server.directory()).get("online-mode"));
		} catch (IOException e) {
			uncheckedAccounts = false;
		}
		return suggestions(server.kind(), Target.of(server), uncheckedAccounts);
	}

	private static List<Project> suggestions(ServerKind kind, Target target, boolean uncheckedAccounts) throws ServerException {
		String version = target.versions.getFirst();
		List<Pick> picks = PICKS.stream().filter(pick -> pick.kinds.contains(kind) && (uncheckedAccounts || !pick.uncheckedAccounts)).toList();
		Map<String, Project> present = new HashMap<>();
		try {
			JsonArray facets = target.facets(List.of(version));
			facets.add(any("project_id:", picks.stream().map(pick -> pick.project.id).toList()));
			for (Project project : find("", facets, 0, MAX_PAGE).projects) present.put(project.id, project);
		} catch (ServerException e) {
			// Sans réseau, le tableau de Portcraft suffit pour les plugins. Il ne dit rien des mods.
			if (e.reason() != ServerException.Reason.NETWORK || !target.plugins || !VERSIONS.contains(version)) throw e;
			for (Pick pick : picks) if (!pick.except.contains(version)) present.put(pick.project.id, pick.project);
		}
		return picks.stream().filter(pick -> !present.containsKey(pick.insteadOf)).map(pick -> present.get(pick.project.id))
				.filter(project -> project != null).toList();
	}

	/** Ce que fait ce projet, dit simplement dans les deux langues, ou {@code null} si ce n'est pas un de ceux que Portcraft propose. */
	public static Property.Words phrase(Project project) {
		return PICKS.stream().filter(pick -> pick.project.id.equals(project.id)).map(Pick::words).findFirst().orElse(null);
	}

	/**
	 * Les plugins de ce dossier qui peuvent expulser ou bannir des amis sans raison. Par le relais, tous les amis ont l'adresse 127.0.0.1 :
	 * GriefPrevention y voit un seul joueur avec plusieurs comptes. Vide une fois ses réglages changés.
	 */
	public static List<String> unfairToGuests(Path plugins) {
		try {
			if (JarInfo.jars(plugins, false).stream().noneMatch(file -> JarInfo.plugin(file).names().contains("griefprevention"))) return List.of();
			Map<String, List<String>> settings = JarInfo.yaml(Files.readString(plugins.resolve("GriefPreventionData/config.yml")));
			boolean fixed = List.of("0").equals(settings.get("GriefPrevention/MaxPlayersPerIpAddress"))
					&& List.of("false").equals(settings.get("GriefPrevention/SmartBan"));
			return fixed ? List.of() : List.of("GriefPrevention");
		} catch (ServerException e) {
			return List.of();
		} catch (IOException e) {
			// Pas encore lancé : il prendra ses réglages d'origine.
			return List.of("GriefPrevention");
		}
	}

	/**
	 * Télécharge la dernière version compatible, et ce dont elle a absolument besoin, dans ce dossier.
	 * Remplace une version plus ancienne du même projet. Renvoie les fichiers posés.
	 * Un serveur à mods doit être donné en entier, voir {@link #install(String, SavedServer, Progress)}.
	 */
	public static List<Path> install(String project, ServerKind kind, String gameVersion, Path folder, Progress progress) throws ServerException {
		return install(project, Target.of(kind, "", gameVersion), folder, progress).files;
	}

	/**
	 * Installe la dernière version compatible, et ce dont elle a absolument besoin, dans le dossier de plugins ou de mods de ce serveur.
	 * Une version plus ancienne va dans « portcraft-corbeille ». En cas d'échec, le dossier reste comme avant.
	 *
	 * @param project {@link Project#id()} ou {@link Project#slug()}
	 */
	public static Installed install(String project, SavedServer server, Progress progress) throws ServerException {
		return install(project, Target.of(server), server.kind().plugins() ? server.plugins() : server.mods(), progress);
	}

	private static Installed install(String project, Target target, Path folder, Progress progress) throws ServerException {
		progress.at(Progress.Step.LOOKING, "");
		try (Placement placement = new Placement(folder)) {
			return new Installation(target, Map.of(), scan(folder, target, progress), placement, progress).run(List.of(project));
		}
	}

	/** Installe exactement ces versions, choisies pour aller ensemble, et ce dont elles ont besoin. */
	static Installed install(List<Version> chosen, Target target, Path folder, Progress progress) throws ServerException {
		progress.at(Progress.Step.LOOKING, "");
		Map<String, Version> byProject = new LinkedHashMap<>();
		for (Version version : chosen) byProject.put(version.project, version);
		try (Placement placement = new Placement(folder)) {
			return new Installation(target, byProject, scan(folder, target, progress), placement, progress).run(byProject.keySet());
		}
	}

	/**
	 * Reconnaît des fichiers à leur SHA-512. Un fichier inconnu du catalogue est absent de la réponse.
	 *
	 * @param known rempli lot par lot : une panne au milieu garde les réponses déjà reçues
	 */
	static void identify(Collection<String> hashes, Map<String, Version> known) throws ServerException {
		List<String> all = List.copyOf(hashes);
		for (int i = 0; i < all.size(); i += BATCH) {
			JsonObject question = new JsonObject();
			question.add("hashes", array(all.subList(i, Math.min(all.size(), i + BATCH))));
			question.addProperty("algorithm", "sha512");
			for (Map.Entry<String, JsonElement> entry : object(Web.json(api + "/version_files", question)).entrySet()) {
				if (entry.getValue() instanceof JsonObject version) known.put(JarInfo.lower(entry.getKey()), Version.of(version));
			}
		}
	}

	/** Le chargeur d'un serveur à mods, comme l'appelle le catalogue, ou {@code null}. */
	static String loader(String brand) {
		String name = JarInfo.lower(String.valueOf(brand));
		// « NeoForge » contient « Forge » : l'ordre compte.
		return Stream.of("neoforge", "forge", "fabric", "quilt").filter(name::contains).findFirst().orElse(null);
	}

	/** 26.4.1 donne 26.4, et 1.21.2 donne 1.21.1. {@code null} pour la première d'une série : la série d'avant est trop différente. */
	static String previous(String gameVersion) {
		Matcher matcher = Pattern.compile("(\\d+\\.\\d+)\\.(\\d{1,3})").matcher(gameVersion);
		if (!matcher.matches()) return null;
		int patch = Integer.parseInt(matcher.group(2));
		return patch <= 1 ? matcher.group(1) : matcher.group(1) + "." + (patch - 1);
	}

	/**
	 * Ce qu'un serveur sait charger, dans les mots du catalogue.
	 *
	 * @param versions celle du jeu, puis celle qui la précède dans la même série s'il y en a une
	 */
	record Target(boolean plugins, List<String> loaders, List<String> versions) {
		static Target of(SavedServer server) throws ServerException {
			return of(server.kind(), server.brand(), server.gameVersion());
		}

		static Target of(ServerKind kind, String brand, String gameVersion) throws ServerException {
			if (kind == ServerKind.VANILLA) throw nothing("ce serveur ne charge ni plugins ni mods");
			if (gameVersion == null) throw nothing("version du jeu inconnue : le serveur doit démarrer une première fois");
			List<String> loaders = kind.plugins() ? pluginLoaders(brand, gameVersion) : modLoaders(brand);
			String previous = previous(gameVersion);
			return new Target(kind.plugins(), loaders, previous == null ? List.of(gameVersion) : List.of(gameVersion, previous));
		}

		private static List<String> modLoaders(String brand) throws ServerException {
			String loader = loader(brand);
			if (loader == null) throw nothing("chargeur de mods inconnu");
			return loader.equals("quilt") ? List.of("quilt", "fabric") : List.of(loader);
		}

		/** Un plugin fait pour Paper seul ne marche pas sur un serveur qui n'offre que Spigot. */
		private static List<String> pluginLoaders(String brand, String gameVersion) {
			String name = JarInfo.lower(String.valueOf(brand));
			if (name.contains("folia")) return List.of("folia");
			if (name.contains("purpur")) return List.of("purpur", "paper", "spigot", "bukkit");
			if (name.contains("bukkit")) return List.of("bukkit");
			// Arclight n'offre l'interface de Paper que depuis 26.1.
			boolean spigot = name.contains("spigot") || name.contains("silkard") || name.contains("arclight") && gameVersion.startsWith("1.");
			return spigot ? List.of("spigot", "bukkit") : List.of("paper", "spigot", "bukkit");
		}

		/** Dans une même liste, un seul critère suffit ; toutes les listes doivent être satisfaites. */
		JsonArray facets(List<String> versions) {
			JsonArray facets = new JsonArray();
			facets.add(any("project_type:", List.of(plugins ? "plugin" : "mod")));
			facets.add(any("categories:", loaders));
			facets.add(any("versions:", versions));
			if (!plugins) facets.add(any("server_side:", List.of("required", "optional", "unknown")));
			return facets;
		}

		JarInfo read(Path file) {
			return plugins ? JarInfo.plugin(file) : JarInfo.mod(file);
		}
	}

	/**
	 * Une version publiée d'un projet.
	 *
	 * @param label comme « 5.13.3-SNAPSHOT+1180 », écrit librement par l'auteur
	 * @param trial 0 pour une version finie, 1 pour une bêta, 2 pour une alpha
	 * @param environment où elle sert, comme « client_only » ; vide si l'auteur ne l'a pas dit
	 */
	record Version(String project, String label, int trial, Instant published, List<String> gameVersions, List<String> loaders, String environment,
			Remote file, List<Need> needs) {
		static Version of(JsonObject json) {
			JsonObject main = new JsonObject();
			List<JsonObject> files = objects(json, "files");
			// Quelques versions n'ont pas de fichier principal : le premier en tient lieu.
			if (!files.isEmpty()) main = files.stream().filter(file -> bool(file, "primary")).findFirst().orElse(files.getFirst());
			JsonObject hashes = main.get("hashes") instanceof JsonObject object ? object : new JsonObject();
			List<Need> needs = new ArrayList<>();
			for (JsonObject need : objects(json, "dependencies")) {
				if (!JarInfo.text(need, "dependency_type").equals("required")) continue;
				needs.add(new Need(JarInfo.text(need, "project_id"), JarInfo.text(need, "version_id"), JarInfo.clean(JarInfo.text(need, "file_name"), JarInfo.MAX_NAME)));
			}
			String type = JarInfo.text(json, "version_type");
			return new Version(JarInfo.text(json, "project_id"), JarInfo.text(json, "version_number"), type.equals("release") ? 0 : type.equals("beta") ? 1 : 2,
					date(JarInfo.text(json, "date_published")), texts(json, "game_versions"), texts(json, "loaders"), JarInfo.text(json, "environment"),
					new Remote(JarInfo.text(main, "filename"), JarInfo.text(main, "url"), number(main, "size"), JarInfo.lower(JarInfo.text(hashes, "sha512"))),
					needs);
		}

		boolean fits(Target target, String gameVersion) {
			return gameVersions.contains(gameVersion) && !Collections.disjoint(loaders, target.loaders);
		}

		boolean fits(Target target) {
			return target.versions.stream().anyMatch(version -> fits(target, version));
		}

		private static Instant date(String text) {
			try {
				return OffsetDateTime.parse(text).toInstant();
			} catch (DateTimeParseException e) {
				return Instant.EPOCH;
			}
		}
	}

	/** Un fichier à télécharger. Tout vient d'Internet : rien n'est sûr avant {@link #check()}. */
	record Remote(String name, String url, long size, String hash) {
		/** Refuse ce qui s'écrirait ailleurs, ce qui vient d'ailleurs et ce qui ne se vérifie pas. */
		void check() throws ServerException {
			boolean safe = name.length() > 4 && name.length() <= 150 && name.endsWith(".jar") && !name.contains("..")
					&& !Pattern.compile("[/\\\\:*?\"<>|\\p{C}]").matcher(name).find()
					// Des noms que Windows garde pour lui.
					&& !name.matches("(?i)(con|prn|aux|nul|com\\d|lpt\\d)\\..*");
			if (!safe) throw nothing("nom de fichier refusé : " + JarInfo.clean(name, JarInfo.MAX_NAME));
			if (!trusted()) throw nothing(name + " : adresse refusée");
			if (size <= 0 || size > MAX_FILE) throw nothing(name + " : taille refusée");
			if (!hash.matches("[0-9a-f]{128}")) throw new ServerException(ServerException.Reason.CHECKSUM_MISMATCH, name + " : empreinte absente");
		}

		private boolean trusted() {
			try {
				return url.startsWith(storage) && URI.create(url).getHost() != null;
			} catch (IllegalArgumentException e) {
				return false;
			}
		}
	}

	/** Un projet indispensable à un autre ; il peut n'être désigné que par une version, ou par un fichier extérieur au catalogue. */
	private record Need(String project, String version, String file) {
	}

	/**
	 * Un projet que Portcraft propose.
	 *
	 * @param except versions du jeu où il manque sur Paper, au 24 décembre 2026 ; ne sert que sans réseau
	 * @param insteadOf identifiant d'un projet qui fait la même chose en mieux : inutile de montrer les deux
	 * @param uncheckedAccounts vrai s'il ne sert qu'aux serveurs qui ne vérifient pas les comptes
	 */
	private record Pick(Project project, Set<ServerKind> kinds, List<String> except, String insteadOf, boolean uncheckedAccounts, Property.Words words) {
	}

	private static List<Pick> picks() {
		try (InputStream in = Modrinth.class.getResourceAsStream("suggestions.json")) {
			if (in == null) throw new IOException("suggestions absentes du jar");
			List<Pick> picks = new ArrayList<>();
			for (JsonElement element : JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonArray()) {
				JsonObject json = element.getAsJsonObject();
				Set<ServerKind> kinds = new HashSet<>();
				for (String kind : texts(json, "kinds")) kinds.add(ServerKind.valueOf(kind));
				Property.Words words = new Property.Words(JarInfo.text(json, "english"), JarInfo.text(json, "french"));
				Project project = new Project(JarInfo.text(json, "id"), JarInfo.text(json, "slug"), JarInfo.text(json, "title"), words.english(), "",
						JarInfo.text(json, "license"), 0);
				picks.add(new Pick(project, kinds, texts(json, "except"), JarInfo.text(json, "insteadOf"), bool(json, "uncheckedAccounts"), words));
			}
			return List.copyOf(picks);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Un fichier déjà dans le dossier.
	 *
	 * @param version {@code null} s'il est inconnu du catalogue
	 */
	private record Present(Path file, boolean enabled, JarInfo info, Version version) {
		boolean of(String project) {
			return version != null && version.project.equals(project);
		}
	}

	private static List<Present> scan(Path folder, Target target, Progress progress) throws ServerException {
		Map<Path, String> hashes = new HashMap<>();
		List<Path> files = JarInfo.jars(folder, true);
		for (Path file : files) {
			progress.check();
			try {
				hashes.put(file, Web.hash(file, "SHA-512"));
			} catch (IOException e) {
				throw new ServerException(ServerException.Reason.FILES, file.getFileName() + " : " + e, e);
			}
		}
		Map<String, Version> known = new HashMap<>();
		identify(hashes.values(), known);
		List<Present> present = new ArrayList<>();
		for (Path file : files) {
			Version version = known.get(hashes.get(file));
			// Une version peut réunir plusieurs plugins ; seul le fichier principal est celui que Portcraft installe.
			if (version != null && !version.file.hash.equals(hashes.get(file))) version = null;
			present.add(new Present(file, JarInfo.lower(file.toString()).endsWith(".jar"), target.read(file), version));
		}
		return present;
	}

	static List<Version> versions(String project, Target target) throws ServerException {
		JsonElement answer = Web.json(api + "/project/" + id(project) + "/version?loaders=" + encode(array(target.loaders).toString())
				+ "&game_versions=" + encode(array(target.versions).toString()) + "&include_changelog=false");
		if (!(answer instanceof JsonArray array)) throw unexpected();
		List<Version> versions = new ArrayList<>();
		for (JsonElement element : array) if (element instanceof JsonObject json) versions.add(Version.of(json));
		return versions;
	}

	/** La version finie la plus récente ; à défaut une bêta, puis une alpha ; à défaut, les mêmes pour la version précédente du jeu. */
	private static Version best(List<Version> versions, Target target) {
		Comparator<Version> order = Comparator.comparingInt(Version::trial).thenComparing(Version::published, Comparator.reverseOrder());
		for (String gameVersion : target.versions) {
			Optional<Version> best = versions.stream().filter(version -> version.fits(target, gameVersion)).min(order);
			if (best.isPresent()) return best.get();
		}
		return null;
	}

	/** Une installation en cours : ce qu'il reste à chercher, et ce qui attend d'être posé. */
	private static final class Installation {
		/**
		 * Un projet à installer.
		 *
		 * @param name celui sous lequel un plugin l'a demandé, ou {@code null}
		 */
		private record Wanted(String project, int depth, String name) {
		}

		private final Target target;
		/** Les versions imposées, par projet. Les autres sont choisies ici. */
		private final Map<String, Version> chosen;
		private final List<Present> present;
		private final Placement placement;
		private final Progress progress;

		private final Deque<Wanted> queue = new ArrayDeque<>();
		private final Set<String> seen = new HashSet<>();
		/** Ce que le dossier contiendra à la fin, et ce dont les nouveaux venus ont besoin, d'après les fichiers eux-mêmes. */
		private final Set<String> names = new HashSet<>();
		private final Set<String> needed = new LinkedHashSet<>();
		private final List<Path> kept = new ArrayList<>();
		private final Set<Path> replaced = new LinkedHashSet<>();
		private final Set<String> missing = new LinkedHashSet<>();
		private boolean declared = true;
		private boolean stable = true;

		Installation(Target target, Map<String, Version> chosen, List<Present> present, Placement placement, Progress progress) {
			this.target = target;
			this.chosen = chosen;
			this.present = present;
			this.placement = placement;
			this.progress = progress;
			for (Present here : present) if (here.enabled) names.addAll(here.info.names());
		}

		Installed run(Collection<String> projects) throws ServerException {
			for (String project : projects) queue.add(new Wanted(project, 0, null));
			while (!queue.isEmpty()) {
				Wanted wanted = queue.poll();
				progress.check();
				if (seen.add(wanted.project)) resolve(wanted);
				// Seulement une fois le reste installé : ce qui manque était peut-être en chemin.
				if (queue.isEmpty()) askByName(wanted.depth + 1);
			}
			for (String name : needed) if (!names.contains(JarInfo.lower(name))) missing.add(name);
			progress.check();
			List<Path> files = new ArrayList<>(kept);
			files.addAll(placement.commit(replaced));
			return new Installed(List.copyOf(files), declared, stable, List.copyOf(missing));
		}

		private void askByName(int depth) {
			for (String name : needed) {
				String project = KNOWN.get(JarInfo.lower(name));
				if (project != null && !names.contains(JarInfo.lower(name)) && !seen.contains(project)) queue.add(new Wanted(project, depth, name));
			}
		}

		private void resolve(Wanted wanted) throws ServerException {
			boolean asked = wanted.depth == 0;
			// Ce dont un autre a besoin est laissé tel quel s'il est déjà là : c'est le choix du joueur.
			if (!asked && present.stream().anyMatch(here -> here.enabled && here.of(wanted.project) && here.version.fits(target))) return;
			if (wanted.depth > MAX_DEPTH || seen.size() > MAX_PROJECTS) throw nothing("trop de dépendances");
			progress.at(Progress.Step.LOOKING, wanted.name == null ? "" : wanted.name);
			Version best = chosen.get(wanted.project);
			if (best == null) best = best(asked ? versions(wanted.project, target) : versionsOrNone(wanted.project), target);
			if (best == null) {
				String name = wanted.name != null ? wanted.name : title(wanted.project);
				// Un plugin incomplet reste éteint ; un mod incomplet empêche tout le serveur de démarrer.
				if (asked || !target.plugins) throw nothing(name + " : rien pour Minecraft " + target.versions.getFirst());
				missing.add(name);
				return;
			}
			// Le projet a pu être demandé par son nom court.
			seen.add(best.project);
			Version latest = best;
			Optional<Present> upToDate = present.stream().filter(here -> here.enabled && here.of(latest.project) && serves(here.version, latest)).findFirst();
			if (upToDate.isPresent()) {
				if (!upToDate.get().version.file.hash.equals(latest.file.hash)) best = upToDate.get().version;
				kept.add(upToDate.get().file);
				need(upToDate.get().info);
			} else {
				download(best, asked);
			}
			declared &= best.gameVersions.contains(target.versions.getFirst());
			stable &= best.trial == 0;
			for (Need need : best.needs) {
				String project = !need.project.isEmpty() ? need.project : need.version.isEmpty() ? "" : projectOf(need.version);
				if (!project.isEmpty()) queue.add(new Wanted(project, wanted.depth + 1, null));
				else if (!need.file.isEmpty()) missing.add(need.file);
			}
		}

		/** Un même fichier peut être publié deux fois, comme plugin et comme mod : seule son empreinte le reconnaît alors. */
		private boolean serves(Version here, Version latest) {
			if (here.file.hash.equals(latest.file.hash)) return true;
			return !chosen.containsKey(latest.project) && here.fits(target) && !here.published.isBefore(latest.published);
		}

		private void download(Version version, boolean asked) throws ServerException {
			version.file.check();
			Path file = placement.add(version.file.name);
			Web.file(version.file.url, file, new Web.Hash("SHA-512", version.file.hash), version.file.size, progress);
			JarInfo info = target.read(file);
			if (!asked && present.stream().anyMatch(here -> here.enabled && here.version == null && here.info.same(info))) {
				// Le joueur l'a déjà, dans une version que le catalogue ne connaît pas : on ne le découvre qu'ici, par son nom.
				placement.remove(file);
				return;
			}
			names.addAll(info.names());
			need(info);
			for (Present here : present) if (here.of(version.project) || here.info.same(info)) replaced.add(here.file);
		}

		private void need(JarInfo info) {
			if (target.plugins) needed.addAll(info.depends());
			// Un mod peut contenir ses propres bibliothèques. Seule Fabric API se demande à coup sûr : une de trop ne gêne pas.
			else if (target.loaders.contains("fabric") && info.depends().stream().anyMatch(name -> FABRIC_API_PART.matcher(name).matches())) needed.add("fabric-api");
		}

		/** Un projet retiré du catalogue ne doit pas empêcher d'installer ce qui en dépend. */
		private List<Version> versionsOrNone(String project) throws ServerException {
			try {
				return versions(project, target);
			} catch (ServerException e) {
				if (e.reason() != ServerException.Reason.NOT_AVAILABLE) throw e;
				return List.of();
			}
		}
	}

	private static String projectOf(String version) throws ServerException {
		return JarInfo.text(object(Web.json(api + "/version/" + id(version))), "project_id");
	}

	/** Son nom si le catalogue le donne, sinon son identifiant. */
	private static String title(String project) {
		try {
			String title = JarInfo.clean(JarInfo.text(object(Web.json(api + "/project/" + id(project))), "title"), JarInfo.MAX_NAME);
			if (!title.isEmpty()) return title;
		} catch (ServerException e) {
			// Ce n'est que pour l'affichage.
		}
		return JarInfo.clean(project, JarInfo.MAX_NAME);
	}

	static String id(String text) throws ServerException {
		if (!ID.matcher(text).matches()) throw nothing("identifiant refusé");
		return encode(text);
	}

	static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
	}

	static JsonArray any(String prefix, List<String> values) {
		return array(values.stream().map(value -> prefix + value).toList());
	}

	static JsonArray array(Collection<String> values) {
		JsonArray array = new JsonArray();
		values.forEach(array::add);
		return array;
	}

	static JsonObject object(JsonElement answer) throws ServerException {
		if (answer instanceof JsonObject object) return object;
		throw unexpected();
	}

	static List<JsonObject> objects(JsonObject json, String key) {
		List<JsonObject> all = new ArrayList<>();
		if (json.get(key) instanceof JsonArray array) for (JsonElement element : array) if (element instanceof JsonObject object) all.add(object);
		return all;
	}

	static List<String> texts(JsonObject json, String key) {
		List<String> all = new ArrayList<>();
		if (json.get(key) instanceof JsonArray array) for (JsonElement element : array) if (element instanceof JsonPrimitive value) all.add(value.getAsString());
		return all;
	}

	static long number(JsonObject json, String key) {
		try {
			return json.get(key) instanceof JsonPrimitive value && value.isNumber() ? value.getAsLong() : 0;
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	static boolean bool(JsonObject json, String key) {
		return json.get(key) instanceof JsonPrimitive value && value.isBoolean() && value.getAsBoolean();
	}

	static ServerException nothing(String detail) {
		return new ServerException(ServerException.Reason.NOT_AVAILABLE, detail);
	}

	private static ServerException unexpected() {
		return new ServerException(ServerException.Reason.NETWORK, "réponse inattendue du catalogue");
	}
}
