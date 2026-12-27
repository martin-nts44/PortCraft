package portcraft.mods;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.UserDefinedFileAttributeView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import portcraft.core.Replace;
import portcraft.server.ModCatalog;
import portcraft.server.ModJar;
import portcraft.server.ServerException;
import portcraft.server.ServerException.Reason;

/**
 * Attend le fichier que le joueur prend lui-même dans son navigateur. Ne regarde que les {@code .jar} arrivés depuis la création de cet objet,
 * ou de celui dont il est la suite, et n'envoie rien. Le fichier du joueur est copié, jamais déplacé ni effacé.
 *
 * <p>Appeler {@link #look} toutes les deux secondes, hors du fil du jeu, tant que l'écran est ouvert.
 */
public final class DownloadWatch {
	public enum Match {
		/** Exactement le fichier de l'hôte. */
		SAME_FILE,
		/** Le même mod dans la même version, mais pas le même fichier. */
		SAME_VERSION,
		/** Le bon mod, sans que l'on puisse comparer sa version à celle de l'hôte : le joueur doit confirmer. */
		SAME_MOD,
		/** Le bon mod, dans une autre version. */
		OTHER_VERSION,
		/** Un autre fichier : à ignorer, le joueur télécharge ce qu'il veut. */
		OTHER,
		/** Aucun fichier précis n'était attendu : au joueur de dire si c'est le bon. */
		ANY
	}

	public enum Place {
		CURSEFORGE,
		MODRINTH,
		/** Un autre site, voir {@link Arrival#site}. */
		OTHER,
		/** Rien ne le dit : le joueur doit confirmer qu'il l'a bien pris au bon endroit. */
		UNKNOWN
	}

	/**
	 * Un fichier complet.
	 *
	 * @param site le nom du site d'où il vient, ou une chaîne vide
	 */
	public record Arrival(Path file, Match match, Place place, String site, long size, String sha512) {
		/** Vrai s'il peut être proposé avec un simple « L'ajouter ? ». */
		public boolean trusted() {
			return fits() && match != Match.SAME_MOD && (place == Place.CURSEFORGE || place == Place.MODRINTH);
		}

		/** Vrai si c'est le mod attendu, ou si aucun n'était attendu. */
		public boolean fits() {
			return match != Match.OTHER_VERSION && match != Match.OTHER;
		}
	}

	/** Assez pour reconnaître un fichier que l'on a déjà vu. */
	private record Look(long size, long time) {
	}

	private static final Pattern HOST = Pattern.compile("(?im)^HostUrl=(https?)://([A-Za-z0-9.-]+)(?::\\d+)?(?:[/?#].*)?$");
	private static final String MARK = "Zone.Identifier";
	private static final int MAX_MARK = 16 * 1024;

	private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
	private static final String DOWNLOADS = "{374DE290-123F-4565-9164-39C4925E467B}";

	private final Path folder;
	private final SheetMod wanted;
	private final String loader;
	/** Ce qui était là avant le clic. */
	private final Map<Path, Look> before;
	/** Ce qui a déjà été examiné. */
	private final Map<Path, Look> seen = new HashMap<>();
	/** Les nouveaux venus, tels que vus la fois d'avant : un téléchargement en cours grossit encore. */
	private final Map<Path, Look> growing = new HashMap<>();

	private DownloadWatch(Path folder, SheetMod wanted, String loader, Map<Path, Look> before) {
		this.folder = folder;
		this.wanted = wanted;
		this.loader = loader;
		this.before = Map.copyOf(before);
	}

	/** Attend le mod d'un ami. À créer juste avant d'ouvrir la page : seul ce qui arrive ensuite compte. */
	public static DownloadWatch mod(Path folder, SheetMod wanted, String loader) throws ServerException {
		return new DownloadWatch(folder, wanted, loader, jars(folder));
	}

	/** Attend n'importe quel {@code .jar}, un plugin ou un mod pour un serveur : le joueur choisit, puis {@code Addons.add} contrôle. */
	public static DownloadWatch any(Path folder) throws ServerException {
		return new DownloadWatch(folder, null, "", jars(folder));
	}

	/** La même attente, reprise à son début : ce qui est arrivé depuis le premier clic compte de nouveau, même déjà donné. */
	public DownloadWatch again() {
		return new DownloadWatch(folder, wanted, loader, before);
	}

	/** Les fichiers arrivés depuis la dernière fois, complets. Chacun n'est donné qu'une fois, sauf s'il change. */
	public List<Arrival> look() throws ServerException {
		List<Arrival> arrivals = new ArrayList<>();
		Map<Path, Look> now = jars(folder);
		growing.keySet().retainAll(now.keySet());
		for (Map.Entry<Path, Look> each : now.entrySet()) {
			Path file = each.getKey();
			Look look = each.getValue();
			if (look.equals(before.get(file)) || look.equals(seen.get(file)) || !look.equals(growing.put(file, look)) || look.size == 0) continue;
			if (unfinished(file)) continue;
			Arrival arrival = examine(file);
			// Encore tenu par le navigateur ou l'antivirus, ou archive incomplète : la prochaine fois sera peut-être la bonne.
			if (arrival == null) continue;
			seen.put(file, look);
			growing.remove(file);
			if (arrival.match != Match.OTHER) arrivals.add(arrival);
		}
		return arrivals;
	}

	/** Examine un fichier que le joueur a choisi ou déposé lui-même. {@code null} si ce n'est pas un {@code .jar} complet. */
	public Arrival examine(Path file) {
		try {
			long size = Files.size(file);
			if (!isJar(file) || size == 0 || size > Bounds.MAX_FILE || !ModJar.isComplete(file)) return null;
			String hash = "";
			Match match = Match.ANY;
			if (wanted != null) {
				ModJar jar = ModJar.read(file, loader);
				boolean same = size == wanted.size() && !wanted.sha512().isEmpty() && (hash = ModCatalog.hash(file)).equals(wanted.sha512());
				// L'empreinte vient de l'hôte : le contenu du fichier doit aussi être celui qu'il annonce.
				match = !jar.has(wanted.id()) ? Match.OTHER : same ? Match.SAME_FILE : jar.has(wanted.id(), wanted.version()) ? Match.SAME_VERSION
						: wanted.version().isBlank() || jar.hidesVersion(wanted.id()) ? Match.SAME_MOD : Match.OTHER_VERSION;
			}
			if (hash.isEmpty() && match != Match.OTHER) hash = ModCatalog.hash(file);
			String site = site(file);
			return new Arrival(file, match, place(site), site, size, hash);
		} catch (IOException e) {
			return null;
		}
	}

	/**
	 * Copie ce fichier dans ce dossier, et contrôle la copie. Renvoie la copie.
	 *
	 * @param confirmed vrai si le joueur a dit d'où vient ce fichier : indispensable quand {@link Arrival#trusted} est faux
	 */
	public static Path keep(Arrival arrival, Path folder, boolean confirmed) throws ServerException {
		String name = arrival.file.getFileName().toString();
		if (!arrival.fits()) throw new ServerException(Reason.OTHER_JAR, name + " n'est pas le mod attendu");
		if (!arrival.trusted() && !confirmed) throw new ServerException(Reason.OTHER_JAR, name + " : provenance à confirmer");
		if (!ModPlan.safe(name)) name = "mod.jar";
		Path partial = null;
		try {
			Files.createDirectories(folder);
			if (Files.getFileStore(folder).getUsableSpace() < 2 * arrival.size) throw new ServerException(Reason.DISK_FULL, name);
			partial = Files.createTempFile(folder, "portcraft-", ".part");
			Files.copy(arrival.file, partial, StandardCopyOption.REPLACE_EXISTING);
			// La copie est à Portcraft, même si l'original est protégé.
			partial.toFile().setWritable(true);
			// Le fichier du joueur a pu changer depuis qu'il a dit oui.
			if (!ModCatalog.hash(partial).equals(arrival.sha512)) throw new ServerException(Reason.CHECKSUM_MISMATCH, name + " a changé");
			for (int i = 1;; i++) {
				Path target = folder.resolve(i == 1 ? name : name.substring(0, name.length() - ".jar".length()) + " (" + i + ").jar");
				boolean here = Files.exists(target);
				if (here && (Files.size(target) != arrival.size || !ModCatalog.hash(target).equals(arrival.sha512))) continue;
				if (!here) Replace.move(partial, target);
				// Pour un serveur, ce dossier n'est pas celui des mods d'un ami.
				if (arrival.match != Match.ANY) WaitingFiles.note(target, arrival.sha512);
				return target;
			}
		} catch (IOException e) {
			throw ModPlan.failure(arrival.file, e);
		} finally {
			try {
				if (partial != null) Files.deleteIfExists(partial);
			} catch (IOException e) {
				// Un fichier d'attente de trop ne gêne rien.
			}
		}
	}

	private static Map<Path, Look> jars(Path folder) throws ServerException {
		Map<Path, Look> jars = new HashMap<>();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
			for (Path file : files) {
				if (!isJar(file)) continue;
				try {
					BasicFileAttributes details = Files.readAttributes(file, BasicFileAttributes.class);
					if (details.isRegularFile()) jars.put(file, new Look(details.size(), details.lastModifiedTime().toMillis()));
				} catch (IOException e) {
					// Il vient de disparaître : le navigateur lui donne un autre nom à la fin.
				}
			}
			return jars;
		} catch (IOException e) {
			throw ModPlan.failure(folder, e);
		} catch (DirectoryIteratorException e) {
			throw ModPlan.failure(folder, e.getCause());
		}
	}

	private static boolean isJar(Path file) {
		return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar");
	}

	/** Firefox réserve d'abord le nom définitif, et écrit à côté. */
	private static boolean unfinished(Path file) {
		return Files.exists(file.resolveSibling(file.getFileName() + ".part")) || Files.exists(file.resolveSibling(file.getFileName() + ".crdownload"));
	}



	/** Le site écrit par le navigateur dans la marque que Windows attache aux téléchargements. Vide sans marque, ou en navigation privée. */
	private static String site(Path file) {
		try {
			UserDefinedFileAttributeView view = Files.getFileAttributeView(file, UserDefinedFileAttributeView.class);
			if (view == null || !view.list().contains(MARK)) return "";
			ByteBuffer mark = ByteBuffer.allocate(Math.min(MAX_MARK, view.size(MARK)));
			view.read(MARK, mark);
			return site(new String(mark.array(), 0, mark.position(), StandardCharsets.UTF_8));
		} catch (IOException | RuntimeException e) {
			return "";
		}
	}

	/** Une adresse non chiffrée garde son « http:// » : n'importe qui sur le chemin a pu répondre à la place du site. */
	static String site(String mark) {
		Matcher matcher = HOST.matcher(mark);
		if (matcher.find()) return (matcher.group(1).equalsIgnoreCase("https") ? "" : "http://") + matcher.group(2).toLowerCase(Locale.ROOT);
		// Une adresse écrite bizarrement, avec un « @ » par exemple, n'est pas une absence d'adresse.
		return Pattern.compile("(?im)^HostUrl=\\s*https?:").matcher(mark).find() ? "?" : "";
	}

	/** Le point compte : « fauxforgecdn.net » n'est pas « forgecdn.net ». */
	static Place place(String site) {
		if (site.isEmpty()) return Place.UNKNOWN;
		if (site.startsWith("http:")) return Place.OTHER;
		if (site.equals("curseforge.com") || site.endsWith(".curseforge.com") || site.equals("forgecdn.net") || site.endsWith(".forgecdn.net")) return Place.CURSEFORGE;
		return site.equals("modrinth.com") || site.endsWith(".modrinth.com") ? Place.MODRINTH : Place.OTHER;
	}

	/** Le vrai dossier Téléchargements du joueur, même déplacé ou traduit. Peut lancer un petit programme de Windows : hors du fil du jeu. */
	public static Path downloads() {
		Path home = Path.of(System.getProperty("user.home"));
		Path found = null;
		try {
			found = WINDOWS ? windows() : linux(home);
		} catch (IOException | RuntimeException e) {
			// Le nom habituel suffit presque toujours, et le joueur peut choisir un autre dossier.
		}
		return found != null && Files.isDirectory(found) ? found : home.resolve("Downloads");
	}

	/** Windows garde le dossier choisi dans son registre. L'export est le seul moyen de le lire sans abîmer les accents. */
	private static Path windows() throws IOException {
		Path file = Files.createTempFile("portcraft-", ".reg");
		try {
			Process reg = new ProcessBuilder(Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"), "System32", "reg.exe").toString(), "export",
					"HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\User Shell Folders", file.toString(), "/y")
					.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
			reg.getOutputStream().close();
			if (!reg.waitFor(5, TimeUnit.SECONDS)) {
				reg.destroyForcibly();
				return null;
			}
			try (InputStream in = Files.newInputStream(file)) {
				return registry(new String(in.readNBytes(1024 * 1024), StandardCharsets.UTF_16), System.getenv());
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} finally {
			Files.deleteIfExists(file);
		}
	}

	/** Lit ce dossier dans un export du registre, ou {@code null}. */
	static Path registry(String export, Map<String, String> variables) {
		// Une valeur longue continue à la ligne suivante, après une barre.
		String text = export.replaceAll("\\\\\\r?\\n\\s*", "");
		Matcher matcher = Pattern.compile("(?im)^\"" + Pattern.quote(DOWNLOADS) + "\"=(?:hex\\(2\\):([0-9a-f,]*)|\"(.*)\")\\r?$").matcher(text);
		if (!matcher.find()) return null;
		String path = matcher.group(2) != null ? matcher.group(2).replace("\\\\", "\\")
				: new String(HexFormat.ofDelimiter(",").parseHex(matcher.group(1)), StandardCharsets.UTF_16LE);
		int end = path.indexOf('\0');
		if (end >= 0) path = path.substring(0, end);
		Matcher variable = Pattern.compile("%([^%]+)%").matcher(path);
		path = variable.replaceAll(each -> Matcher.quoteReplacement(variables.entrySet().stream().filter(entry -> entry.getKey().equalsIgnoreCase(each.group(1)))
				.map(Map.Entry::getValue).findFirst().orElse(each.group())));
		return path.isEmpty() ? null : Path.of(path);
	}

	/** Sous Linux, son nom est traduit pour de bon, et noté dans ce fichier. Sur un Mac, il n'est traduit qu'à l'écran. */
	private static Path linux(Path home) throws IOException {
		Path file = home.resolve(".config/user-dirs.dirs");
		return Files.isRegularFile(file) ? userDirs(Files.readString(file), home) : null;
	}

	static Path userDirs(String text, Path home) {
		Matcher matcher = Pattern.compile("(?m)^\\s*XDG_DOWNLOAD_DIR=\"(\\$HOME/?)?(.*?)/?\"\\s*$").matcher(text);
		if (!matcher.find()) return null;
		String rest = matcher.group(2).replaceAll("\\\\(.)", "$1");
		return matcher.group(1) != null ? home.resolve(rest) : Path.of(rest);
	}
}
