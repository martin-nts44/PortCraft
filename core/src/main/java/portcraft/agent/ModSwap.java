package portcraft.agent;

import java.awt.AWTError;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.WindowConstants;

/**
 * Change les mods du joueur quand son jeu est fermé : un jeu ouvert garde ses mods, et personne ne peut alors les déplacer. Le jeu écrit un
 * plan, lance ce programme, puis se ferme. Tous les fichiers changent de place, ou aucun ; rien n'est effacé.
 *
 * <p>Chaque déplacement se fait en deux fois. D'abord tous les fichiers de départ prennent un nom provisoire à côté d'eux : c'est là que se
 * voit un fichier occupé, avant que rien d'autre n'ait changé. Ensuite chacun prend sa place. Ce qui change de dossier est copié à
 * l'avance, pour qu'il ne reste que des renommages. Chaque phase est notée avant de commencer : si ce programme est coupé, le même plan
 * relancé sait finir ou tout remettre.
 *
 * <p>Une seule classe, qui ne dépend de rien : {@link AgentJar} la copie seule dans un .jar.
 */
public final class ModSwap {
	/** Les fichiers d'un même changement portent le même numéro, et l'une de ces fins. */
	public static final String PLAN = ".plan";
	public static final String STEPS = ".etapes";
	public static final String RESULT = ".resultat";
	/** Sans accent : Windows doit pouvoir le lire partout. */
	public static final String REPAIR = "Portcraft - reparer mes mods";
	/** Tenu par chaque jeu ouvert, pour que ce programme les attende tous. */
	private static final String LOCK = "jeu.verrou";
	/** Écrit par le jeu quand il a fini de démarrer. */
	private static final String STARTED = "jeu.demarre";

	public static final String DONE = "DONE";
	/** Un déplacement a échoué, et les autres ont été défaits. */
	public static final String RESTORED = "RESTORED";
	/** Rien n'a été touché. */
	public static final String NOTHING = "NOTHING";
	/** Un fichier n'a pas pu être remis : à reprendre. */
	public static final String BROKEN = "BROKEN";
	/** Pourquoi rien n'a été touché : le joueur a changé d'avis. */
	private static final String CANCELLED = "CANCELLED";

	/** Noté avant de donner aux fichiers leur nom provisoire. */
	private static final String ASIDE = "ASIDE";
	/** Noté avant de les poser à leur place. */
	private static final String PLACING = "PLACING";
	/** Tout est à sa place. */
	public static final String PLACED = "PLACED";
	/** Noté quand, en défaisant, tous les fichiers ont repris leur nom provisoire. */
	private static final String BACK = "BACK";

	/** Combien de temps attendre un fichier occupé, par un antivirus par exemple. */
	private static final long PATIENCE = Long.getLong("portcraft.patience", 10_000);
	private static final long GAME_PATIENCE = Long.getLong("portcraft.patience.game", 5 * 60_000);
	private static final long OTHER_GAME_PATIENCE = Long.getLong("portcraft.patience.other", 15 * 60_000);
	/** La petite fenêtre ne reste jamais plus longtemps, même oubliée. */
	private static final long WINDOW_LIFE = 12 * 60 * 60_000L;
	private static final long PAUSE = 200;

	private final Path plan;
	private final Path work;
	private final int number;
	private final List<String[]> lines;
	private final List<Path> from = new ArrayList<>();
	private final List<Path> to = new ArrayList<>();
	/** Le nom provisoire de chaque fichier de départ. */
	private final List<Path> aside = new ArrayList<>();
	/** La copie prête à être posée, ou {@code null} pour un fichier qui ne change pas de dossier. */
	private final List<Path> ready = new ArrayList<>();
	private final List<String> names = new ArrayList<>();
	private final List<Long> sizes = new ArrayList<>();
	private final List<String> hashes = new ArrayList<>();
	private Path mods;
	/** Voir {@link #writeRepair}. */
	private Path repair;
	private String language = Locale.getDefault().getLanguage().equals("fr") ? "fr" : "en";
	private String state = NOTHING;
	private String why = "";
	/** Ce qui n'a pas pu être remis, et qu'il faut montrer au joueur. */
	private final List<String> lost = new ArrayList<>();
	/** Vrai si un fichier occupé empêche de tout remettre : il faudra réessayer. */
	private boolean stuck;
	/** La dernière phase commencée. Gardée ici : la relire pourrait échouer au pire moment. */
	private String phase = "";
	/** Vrai entre le clic sur « Remettre comme avant » et la fin du travail : ce programme ne doit pas s'arrêter là. */
	private volatile boolean undoing;
	private volatile boolean undone;
	/** Le dernier essai du bouton « Remettre comme avant ». */
	private ModSwap undo;

	/** @param plan écrit par le jeu, ou par {@link #undo} */
	public ModSwap(Path plan) throws IOException {
		this.plan = plan.toAbsolutePath();
		work = this.plan.getParent().getParent();
		number = number(this.plan);
		lines = read(this.plan);
		for (String[] line : lines) {
			if (line[0].equals("mods")) {
				mods = Path.of(line[1]);
				String end = System.getProperty("os.name").startsWith("Windows") ? ".cmd" : ".sh";
				Path game = mods.getParent();
				// Un nom que ce fichier ne sait pas écrire : le mettre dans le dossier de Portcraft, où tout est proche.
				boolean near = game != null && work.startsWith(game) && isPlain(game.relativize(work).toString());
				repair = (near ? game : work).resolve(REPAIR + end);
			}
			if (!line[0].equals("move")) continue;
			names.add(line[3]);
			sizes.add(Long.parseLong(line[4]));
			hashes.add(line[5]);
			Path start = Path.of(line[6]);
			Path end = Path.of(line[7]);
			from.add(start);
			to.add(end);
			String mark = ".portcraft-" + number;
			aside.add(start.resolveSibling(start.getFileName() + mark));
			ready.add(start.getParent().equals(end.getParent()) ? null : end.resolveSibling(end.getFileName() + mark + ".part"));
		}
	}

	/** Arguments : le plan, le numéro et l'heure de départ du jeu (0 si elle est inconnue), puis « fr », « en », ou « - » pour ne rien montrer. */
	public static void main(String[] args) throws Exception {
		ModSwap swap = new ModSwap(Path.of(args[0]));
		swap.language = args[3];
		boolean french = args[3].equals("fr");
		boolean window = !args[3].equals("-");
		boolean closed = swap.waitForGame(Long.parseLong(args[1]), Long.parseLong(args[2]));
		if (swap.isCancelled()) return;
		if (!closed) {
			// Le joueur a finalement gardé son jeu ouvert : ne pas lui mettre une fenêtre devant.
			swap.giveUp("GAME_OPEN");
			return;
		}
		swap.whenAlone(french, window);
		if (window && !List.of("REPLACED", CANCELLED).contains(swap.why)) swap.show(french);
		// La partie graphique de Java peut rester en vie sans fenêtre.
		System.exit(0);
	}

	/**
	 * Attend la fin du jeu, ou que le joueur renonce. L'heure de départ évite de prendre pour lui un programme qui aurait reçu le même numéro
	 * depuis. Renvoie faux s'il est encore ouvert.
	 */
	private boolean waitForGame(long pid, long start) throws InterruptedException {
		// Zéro : lancé par le fichier de réparation, sans aucun jeu.
		ProcessHandle game = pid == 0 ? null : ProcessHandle.of(pid).orElse(null);
		if (game == null || start != 0 && game.info().startInstant().map(Instant::toEpochMilli).orElse(start) != start) return true;
		long end = System.nanoTime() + GAME_PATIENCE * 1_000_000;
		while (!isCancelled()) {
			long left = (end - System.nanoTime()) / 1_000_000;
			if (left <= 0) return false;
			try {
				game.onExit().get(Math.min(left, 1000), TimeUnit.MILLISECONDS);
				return true;
			} catch (TimeoutException e) {
				// Encore ouvert.
			} catch (ExecutionException e) {
				return true;
			}
		}
		return false;
	}

	/** Le joueur renonce avant que son jeu ne se ferme. Sans effet sur un changement déjà commencé puis coupé, qui doit être fini. */
	public static void cancel(Path plan) throws IOException {
		if (step(plan).isEmpty() && result(plan) == null) {
			write(sibling(plan, RESULT), List.<String[]>of(new String[] { NOTHING, CANCELLED, Long.toString(System.currentTimeMillis()) }));
		}
	}

	private boolean isCancelled() {
		String[] result = result(plan);
		return result != null && result[1].equals(CANCELLED);
	}

	private void whenAlone(boolean french, boolean window) throws InterruptedException {
		long start = System.nanoTime();
		JFrame waiting = null;
		boolean asked = false;
		FileChannel alone;
		while ((alone = lock(work, false)) == null) {
			long waited = (System.nanoTime() - start) / 1_000_000;
			if (waited > OTHER_GAME_PATIENCE) break;
			if (window && !asked && waited > 3000) {
				asked = true;
				waiting = open(french ? "Un autre Minecraft est encore ouvert. Ferme-le aussi : tes mods changeront juste après."
						: "Another Minecraft is still open. Close it too: your mods will change right after.", french, false);
			}
			Thread.sleep(PAUSE);
		}
		if (waiting != null) waiting.dispose();
		try (FileChannel held = alone) {
			if (held == null) giveUp("OTHER_GAME");
			else run();
		} catch (IOException e) {
			// Le verrou est rendu de toute façon à la fin de ce programme.
		}
	}

	/**
	 * Un verrou commun à tous les programmes qui touchent à ces mods, ou {@code null} s'il est pris. Le système le rend tout seul si le
	 * programme qui le tient est tué.
	 *
	 * @param shared vrai pour un jeu : plusieurs peuvent être ouverts à la fois
	 */
	public static FileChannel lock(Path work, boolean shared) {
		FileChannel channel = null;
		try {
			Files.createDirectories(work);
			channel = FileChannel.open(work.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
			if (channel.tryLock(0, Long.MAX_VALUE, shared) != null) return channel;
		} catch (OverlappingFileLockException e) {
			// Pris par ce programme lui-même.
		} catch (IOException e) {
			// Un disque sans verrous : un jeu ouvert se verra quand même, ses fichiers sont occupés.
			if (channel != null) return channel;
		}
		try {
			if (channel != null) channel.close();
		} catch (IOException e) {
			// Rien n'y a été écrit.
		}
		return null;
	}

	/** Fait ce que dit le plan, ou reprend là où il a été coupé. À appeler jeu fermé. Renvoie l'un des quatre états. */
	public String run() {
		String[] old = result(plan);
		if (old != null && !old[0].equals(BROKEN)) {
			state = old[0];
			why = old[1];
			delete(repair);
			return state;
		}
		try {
			phase = step(plan);
		} catch (IOException e) {
			// Sans savoir où ce changement en était, tout geste serait un pari.
			return finish(BROKEN, "BUSY");
		}
		if (phase.equals(PLACED)) return end();
		if (!phase.isEmpty()) return phase.equals(PLACING) && allPlaced() ? end() : back(phase, "INTERRUPTED");
		if (replaced()) return finish(NOTHING, "REPLACED");
		String problem = prepare();
		if (problem != null) {
			clear();
			return finish(NOTHING, problem);
		}
		writeRepair();
		try {
			note(ASIDE);
			for (int i = 0; i < from.size(); i++) rename(from.get(i), aside.get(i));
			note(PLACING);
			for (int i = 0; i < from.size(); i++) rename(source(i), to.get(i));
			note(PLACED);
		} catch (IOException e) {
			return back(phase, e instanceof NoSuchFileException || e instanceof FileAlreadyExistsException ? "CHANGED" : "BUSY");
		}
		return end();
	}

	/** Un plan plus récent annule celui-ci : le joueur a changé d'avis avant de fermer son jeu. */
	private boolean replaced() {
		try (DirectoryStream<Path> plans = Files.newDirectoryStream(plan.getParent(), "*" + PLAN)) {
			for (Path other : plans) if (number(other) > number) return true;
		} catch (IOException | RuntimeException e) {
			// Dans le doute, celui-ci est le bon.
		}
		return false;
	}

	/** Contrôle que rien n'a bougé depuis le plan, puis copie ce qui change de dossier. Renvoie ce qui ne va pas, ou {@code null}. */
	private String prepare() {
		Set<Path> leaving = new HashSet<>(from);
		for (int i = 0; i < from.size(); i++) {
			Path start = from.get(i);
			String gone = start.startsWith(mods) ? "CHANGED" : "MISSING";
			try {
				if (!Files.isRegularFile(start) || Files.size(start) != sizes.get(i) || !patientHash(start).equals(hashes.get(i))) return gone;
				if (exists(to.get(i)) && !leaving.contains(to.get(i))) return "CHANGED";
			} catch (NoSuchFileException e) {
				return gone;
			} catch (IOException e) {
				return "BUSY";
			}
		}
		for (int i = 0; i < from.size(); i++) {
			Path copy = ready.get(i);
			if (copy == null) continue;
			try {
				Files.createDirectories(copy.getParent());
				copy(from.get(i), copy);
				if (!patientHash(copy).equals(hashes.get(i))) return "MISSING";
			} catch (IOException e) {
				return room(copy) < sizes.get(i) ? "DISK" : "BUSY";
			}
		}
		return null;
	}

	private static void copy(Path from, Path to) throws IOException {
		long end = System.nanoTime() + PATIENCE * 1_000_000;
		while (true) {
			try {
				Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
				// Sous Windows, la copie d'un fichier en lecture seule l'est aussi, et ne s'ouvre pas en écriture.
				to.toFile().setWritable(true);
				// Écrit pour de bon avant que l'original ne change de nom : une coupure de courant ne doit rien faire perdre.
				try (FileChannel written = FileChannel.open(to, StandardOpenOption.WRITE)) {
					written.force(true);
				}
				return;
			} catch (IOException e) {
				if (room(to) < Files.size(from)) throw e;
				pause(end, e);
			}
		}
	}

	private static long room(Path file) {
		try {
			return Files.getFileStore(file.getParent()).getUsableSpace();
		} catch (IOException e) {
			return Long.MAX_VALUE;
		}
	}

	private Path source(int i) {
		return ready.get(i) != null ? ready.get(i) : aside.get(i);
	}

	private boolean allPlaced() {
		for (int i = 0; i < from.size(); i++) if (exists(source(i)) || !exists(to.get(i))) return false;
		return true;
	}

	/** Tout est en place : il ne reste que les originaux de ce qui a été copié. */
	private String end() {
		for (int i = 0; i < from.size(); i++) {
			try {
				if (ready.get(i) != null && isOurs(i, to.get(i))) delete(aside.get(i));
			} catch (IOException e) {
				// Sans certitude, garder l'original : son nom n'est pas celui d'un mod.
			}
		}
		return finish(DONE, "");
	}

	/** Vrai si ce fichier est bien celui du plan : après une coupure, le joueur ou son lanceur a pu en mettre un autre à la même place. */
	private boolean isOurs(int i, Path file) throws IOException {
		try {
			return Files.isRegularFile(file) && Files.size(file) == sizes.get(i) && patientHash(file).equals(hashes.get(i));
		} catch (NoSuchFileException e) {
			return false;
		}
	}

	/** Remet chaque fichier où il était, dans l'ordre inverse. */
	private String back(String step, String reason) {
		lost.clear();
		stuck = false;
		if (step.equals(PLACING)) {
			for (int i = from.size() - 1; i >= 0; i--) {
				// Déjà remis par un passage précédent.
				if (exists(source(i)) || !exists(to.get(i)) && exists(from.get(i))) continue;
				try {
					// Un fichier que le joueur a mis là depuis lui appartient.
					if (isOurs(i, to.get(i))) rename(to.get(i), source(i));
					else if (exists(to.get(i)) || ready.get(i) == null) lose(i);
				} catch (IOException e) {
					stuck = true;
					lose(i);
				}
			}
			try {
				if (!stuck) note(BACK);
			} catch (IOException e) {
				// Sans cette note, une nouvelle coupure se démêle encore : voir le contrôle juste au-dessus.
			}
		}
		for (int i = from.size() - 1; i >= 0; i--) {
			if (!exists(aside.get(i))) continue;
			try {
				if (!exists(from.get(i))) rename(aside.get(i), from.get(i));
				// Le lanceur a déjà remis le même fichier : le nôtre est en double.
				else if (isOurs(i, from.get(i))) delete(aside.get(i));
				else {
					// Un autre fichier a pris sa place : garder le nôtre à côté, éteint.
					String name = from.get(i).getFileName().toString();
					int dot = Math.max(0, name.toLowerCase(Locale.ROOT).indexOf(".jar"));
					rename(aside.get(i), from.get(i).resolveSibling(name.substring(0, dot) + " (portcraft-" + number + ").jar.disabled"));
					lose(i);
				}
			} catch (IOException e) {
				stuck = true;
				lose(i);
			}
		}
		if (stuck) return finish(BROKEN, reason);
		clear();
		return finish(step.isEmpty() ? NOTHING : RESTORED, reason);
	}



	private void lose(int i) {
		if (!lost.contains(names.get(i))) lost.add(names.get(i));
	}

	/** Retire les copies d'attente, tant que l'original est là. */
	private void clear() {
		for (int i = 0; i < from.size(); i++) if (ready.get(i) != null && exists(from.get(i))) delete(ready.get(i));
	}

	private static void delete(Path ours) {
		long end = System.nanoTime() + 1_000_000_000L;
		try {
			while (true) {
				try {
					ours.toFile().setWritable(true);
					Files.deleteIfExists(ours);
					return;
				} catch (IOException e) {
					pause(end, e);
				}
			}
		} catch (IOException e) {
			// Son nom n'est pas celui d'un mod : les chargeurs l'ignorent.
		}
	}

	/** Un antivirus ou un jeu qui finit de se fermer peut tenir le fichier quelques instants. N'écrase jamais rien. */
	private static void rename(Path from, Path to) throws IOException {
		long end = System.nanoTime() + PATIENCE * 1_000_000;
		while (true) {
			try {
				Files.move(from, to);
				return;
			} catch (NoSuchFileException | FileAlreadyExistsException e) {
				throw e;
			} catch (IOException e) {
				pause(end, e);
			}
		}
	}

	private static String patientHash(Path file) throws IOException {
		long end = System.nanoTime() + PATIENCE * 1_000_000;
		while (true) {
			try (InputStream in = Files.newInputStream(file)) {
				MessageDigest digest = MessageDigest.getInstance("SHA-512");
				byte[] buffer = new byte[64 * 1024];
				for (int read; (read = in.read(buffer)) >= 0;) digest.update(buffer, 0, read);
				return HexFormat.of().formatHex(digest.digest());
			} catch (NoSuchAlgorithmException e) {
				throw new IllegalStateException(e);
			} catch (NoSuchFileException e) {
				throw e;
			} catch (IOException e) {
				pause(end, e);
			}
		}
	}

	private static void pause(long end, IOException e) throws IOException {
		if (System.nanoTime() > end) throw e;
		try {
			Thread.sleep(PAUSE);
		} catch (InterruptedException stop) {
			throw e;
		}
	}

	private static boolean exists(Path file) {
		return Files.exists(file, LinkOption.NOFOLLOW_LINKS);
	}

	private void note(String step) throws IOException {
		try (FileChannel file = steps()) {
			// Une coupure a pu laisser une ligne à moitié écrite juste avant.
			file.write(ByteBuffer.wrap(("\n" + step + "\n").getBytes(StandardCharsets.UTF_8)));
			file.force(true);
		}
		phase = step;
	}

	/** Seule l'ouverture se réessaie : écrire deux fois une moitié de ligne la rendrait illisible. */
	private FileChannel steps() throws IOException {
		long end = System.nanoTime() + PATIENCE * 1_000_000;
		while (true) {
			try {
				return FileChannel.open(sibling(plan, STEPS), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			} catch (IOException e) {
				pause(end, e);
			}
		}
	}

	/** La dernière phase notée pour ce plan, ou une chaîne vide si aucun fichier n'a bougé. Échoue s'il est impossible de le savoir. */
	public static String step(Path plan) throws IOException {
		String last = "";
		try {
			for (String line : text(sibling(plan, STEPS)).split("\n")) if (List.of(ASIDE, PLACING, PLACED, BACK).contains(line)) last = line;
		} catch (NoSuchFileException e) {
			// Pas encore commencé.
		}
		return last;
	}

	/** Lu aussi par le jeu : pas plus de deux secondes pour un fichier occupé. */
	private static String text(Path file) throws IOException {
		long end = System.nanoTime() + 2_000_000_000L;
		while (true) {
			try {
				return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
			} catch (NoSuchFileException e) {
				throw e;
			} catch (IOException e) {
				pause(end, e);
			}
		}
	}

	/** Le résultat de ce plan : son état, sa raison, son heure, puis les noms de ce qui n'a pas pu être remis. {@code null} s'il n'est pas fini. */
	public static String[] result(Path plan) {
		try {
			List<String[]> lines = read(sibling(plan, RESULT));
			return lines.isEmpty() || lines.getFirst().length < 3 ? null : lines.getFirst();
		} catch (IOException e) {
			return null;
		}
	}

	/** Un changement déjà commencé, puis coupé, reste à reprendre : il ne faut pas l'oublier. */
	private void giveUp(String why) {
		boolean begun;
		try {
			begun = !step(plan).isEmpty();
		} catch (IOException e) {
			begun = true;
		}
		finish(begun ? BROKEN : NOTHING, why);
	}

	/**
	 * Écrit à côté du dossier des mods un petit fichier qui relance ce programme : après une coupure de courant au milieu des renommages, le
	 * jeu ne démarre peut-être plus, et ne peut donc plus réparer lui-même. Sans lui, le changement se fait quand même.
	 */
	private void writeRepair() {
		try {
			Path program = Path.of(ModSwap.class.getProtectionDomain().getCodeSource().getLocation().toURI());
			if (!work.equals(program.getParent())) return;
			String folder = repair.getParent().relativize(work).toString();
			boolean windows = repair.toString().endsWith(".cmd");
			String text;
			if (windows) {
				folder = folder.isEmpty() ? "" : folder + "\\";
				// Windows lit ce fichier dans un vieil alphabet : rien que des chemins courts, à partir de son propre dossier.
				text = "@echo off\r\ncd /d \"%~dp0\"\r\nstart \"\" \"" + javaForWindows() + "\" -Xmx64m -cp \"" + (folder + program.getFileName()).replace("%", "%%") + "\" "
						+ ModSwap.class.getName() + " \"" + (folder + plan.getParent().getFileName() + "\\" + plan.getFileName()).replace("%", "%%") + "\" 0 0 " + language
						+ " & exit\r\n";
			} else {
				folder = folder.isEmpty() ? "" : folder + "/";
				text = "#!/bin/sh\ncd \"$(dirname \"$0\")\" && exec " + quoted(Path.of(System.getProperty("java.home"), "bin", "java").toString()) + " -Xmx64m -cp "
						+ quoted(folder + program.getFileName()) + " " + ModSwap.class.getName() + " " + quoted(folder + plan.getParent().getFileName() + "/" + plan.getFileName())
						+ " 0 0 " + language + "\n";
			}
			try (FileChannel out = FileChannel.open(repair, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
				out.write(ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8)));
				out.force(true);
			}
			if (!windows) repair.toFile().setExecutable(true);
		} catch (IOException | URISyntaxException | RuntimeException e) {
			// Portcraft sait aussi réparer depuis le jeu, s'il démarre.
		}
	}

	private static String quoted(String text) {
		return "'" + text.replace("'", "'\\''") + "'";
	}

	/** Un dossier d'utilisateur en japonais, par exemple, ne s'écrit pas dans ce fichier : Windows le remplacera lui-même. À défaut, le Java du PC. */
	private static String javaForWindows() {
		Path folder = Path.of(System.getProperty("java.home"), "bin");
		Path java = folder.resolve("javaw.exe");
		if (!Files.isRegularFile(java)) java = folder.resolve("java.exe");
		if (isPlain(java.toString())) return java.toString().replace("%", "%%");
		for (String variable : List.of("LOCALAPPDATA", "APPDATA", "USERPROFILE")) {
			String start = System.getenv(variable);
			if (start == null || start.isEmpty() || !java.startsWith(Path.of(start))) continue;
			String rest = Path.of(start).relativize(java).toString();
			if (isPlain(rest)) return "%" + variable + "%\\" + rest.replace("%", "%%");
		}
		return "javaw.exe";
	}

	private static boolean isPlain(String text) {
		return text.chars().allMatch(c -> c >= ' ' && c < 127);
	}

	private String finish(String state, String why) {
		this.state = state;
		this.why = why;
		if (!state.equals(BROKEN)) delete(repair);
		else if (!exists(repair)) writeRepair();
		List<String> line = new ArrayList<>(List.of(state, why, Long.toString(System.currentTimeMillis())));
		line.addAll(lost);
		try {
			write(sibling(plan, RESULT), List.<String[]>of(line.toArray(new String[0])));
		} catch (IOException e) {
			// Portcraft lira alors les étapes.
		}
		return state;
	}

	/** Le fichier qui accompagne ce plan. */
	public static Path sibling(Path plan, String end) {
		String name = plan.getFileName().toString();
		return plan.resolveSibling(name.substring(0, name.length() - PLAN.length()) + end);
	}

	/** Le plan de ce numéro. */
	public static Path plan(Path work, int number) {
		return work.resolve("changements").resolve(String.format(Locale.ROOT, "%04d", number) + PLAN);
	}

	public static int number(Path plan) {
		String name = plan.getFileName().toString();
		return Integer.parseInt(name.substring(0, name.length() - PLAN.length()));
	}

	/** Écrit d'un coup un petit tableau de textes, un par ligne et séparés par des tabulations. */
	public static void write(Path file, List<String[]> lines) throws IOException {
		StringBuilder text = new StringBuilder();
		for (String[] line : lines) {
			for (int i = 0; i < line.length; i++) {
				if (i > 0) text.append('\t');
				// Ailleurs que sous Windows, un nom de fichier peut contenir une tabulation.
				text.append(line[i].replace("%", "%25").replace("\t", "%09").replace("\n", "%0A").replace("\r", "%0D"));
			}
			text.append('\n');
		}
		Files.createDirectories(file.getParent());
		Path partial = file.resolveSibling(file.getFileName() + ".part");
		try (FileChannel out = FileChannel.open(partial, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
			ByteBuffer bytes = ByteBuffer.wrap(text.toString().getBytes(StandardCharsets.UTF_8));
			while (bytes.hasRemaining()) out.write(bytes);
			out.force(true);
		}
		// Sous Windows, un antivirus garde parfois un fichier neuf quelques instants. Appelé aussi par le jeu : pas plus de deux secondes.
		long end = System.nanoTime() + 2_000_000_000L;
		while (true) {
			try {
				Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
				return;
			} catch (IOException e) {
				pause(end, e);
			}
		}
	}

	public static List<String[]> read(Path file) throws IOException {
		List<String[]> lines = new ArrayList<>();
		for (String line : text(file).split("\n")) {
			if (line.isEmpty()) continue;
			String[] parts = line.split("\t", -1);
			for (int i = 0; i < parts.length; i++) {
				parts[i] = parts[i].replace("%09", "\t").replace("%0A", "\n").replace("%0D", "\r").replace("%25", "%");
			}
			lines.add(parts);
		}
		return lines;
	}

	/** Le changement inverse, écrit comme un plan ordinaire : il peut lui aussi être coupé et repris. */
	private ModSwap undo() throws IOException {
		List<String[]> back = new ArrayList<>();
		for (String[] line : lines) if (List.of("mods", "friend", "loader").contains(line[0])) back.add(line);
		back.add(new String[] { "undoes", Integer.toString(number) });
		for (String[] line : lines) {
			if (line[0].equals("move")) back.add(new String[] { "move", line[1], line[2], line[3], line[4], line[5], line[7], line[6] });
		}
		int free = number + 1;
		// Un premier essai raté a déjà pris le numéro suivant.
		while (exists(plan(work, free))) free++;
		Path next = plan(work, free);
		write(next, back);
		return new ModSwap(next);
	}

	/** Dit au joueur où il en est. Se ferme quand le jeu est relancé. */
	private void show(boolean french) throws InterruptedException {
		// Un changement qui défait les autres ne se défait pas à son tour.
		boolean undoable = state.equals(DONE) && !undoes();
		String message = message(french);
		if (undoable) {
			message += french ? "\n\nSi le jeu ne démarre plus, reviens ici et clique sur « Remettre comme avant »."
					: "\n\nIf the game no longer starts, come back here and click “Put them back”.";
		}
		delete(work.resolve(STARTED));
		JFrame frame = open(message, french, undoable);
		long end = System.nanoTime() + WINDOW_LIFE * 1_000_000;
		// Sans écran, le jeu dira le résultat à son prochain lancement.
		while (undoing || frame != null && frame.isDisplayable()) {
			Thread.sleep(1000);
			if (undoing) continue;
			Boolean useful = useful();
			if (useful == null || System.nanoTime() > end) frame.dispose();
			else if (useful != frame.isVisible() && frame.isDisplayable()) SwingUtilities.invokeLater(() -> {
				// Fermée entre-temps par le joueur, elle ne doit pas revenir.
				if (frame.isDisplayable()) frame.setVisible(useful);
			});
		}
	}

	/**
	 * Vrai tant que cette fenêtre peut servir, faux pendant qu'un jeu se lance, et {@code null} une fois le jeu bien démarré. Un jeu peut
	 * encore planter après avoir chargé Portcraft : la fenêtre revient alors, car elle seule sait remettre les mods.
	 */
	private Boolean useful() {
		if (exists(work.resolve(STARTED))) return null;
		return !gameOpen();
	}

	/** À appeler par le jeu quand son écran titre s'affiche : ces mods-là lui conviennent. */
	public static void started(Path work) throws IOException {
		Files.createDirectories(work);
		Files.write(work.resolve(STARTED), new byte[0]);
	}

	private boolean undoes() {
		return lines.stream().anyMatch(line -> line[0].equals("undoes"));
	}

	private boolean gameOpen() {
		try (FileChannel alone = lock(work, false)) {
			return alone == null;
		} catch (IOException e) {
			return false;
		}
	}

	private String undoneMessage(boolean french) {
		try (FileChannel alone = lock(work, false)) {
			if (alone != null) {
				// Un retour coupé au milieu se reprend, il ne se recommence pas.
				if (undo == null || !undo.state.equals(BROKEN)) undo = undo();
				undo.run();
				undone = undo.state.equals(DONE);
				return undo.message(french);
			}
		} catch (IOException e) {
			// Le jeu a déjà repris la main, ou le disque est plein.
		}
		return french ? "Rien n'a changé. Dans le jeu, Portcraft peut aussi remettre tes mods comme avant."
				: "Nothing changed. In the game, Portcraft can also put your mods back.";
	}

	private String message(boolean french) {
		if (state.equals(DONE) && undoes()) {
			return french ? "Tes mods sont comme avant. Relance le jeu quand tu veux." : "Your mods are back as they were. Start the game whenever you like.";
		}
		if (state.equals(DONE)) return french ? "C'est prêt. Relance le jeu comme d'habitude." : "All set. Start the game again as usual.";
		if (state.equals(BROKEN)) {
			String all = lost.isEmpty() ? "" : " (" + String.join(", ", lost) + ")";
			boolean file = exists(repair);
			String name = repair.getFileName().toString();
			if (french) {
				return "Tes mods" + all + " n'ont pas tous pu être remis à leur place. Redémarre ton PC, puis "
						+ (file ? "ouvre le fichier « " + name + " » dans " + repair.getParent() + "." : "relance le jeu : Portcraft réessaiera.");
			}
			return "Some of your mods" + all + " could not be put back. Restart your PC, then "
					+ (file ? "open the file “" + name + "” in " + repair.getParent() + "." : "start the game: Portcraft will try again.");
		}
		// Le joueur ou son lanceur a touché à ces mods pendant la coupure : rien n'est effacé, mais tout n'est pas comme avant.
		String check = lost.isEmpty() ? "" : (french ? "\n\nRegarde ces mods, ils ont changé entre-temps : " : "\n\nCheck these mods, they changed in the meantime: ")
				+ String.join(", ", lost) + ".";
		return reason(french) + check;
	}

	/** Pourquoi rien n'a changé. */
	private String reason(boolean french) {
		return switch (why) {
			case "OTHER_GAME" -> french ? "Rien n'a changé : un autre Minecraft est resté ouvert. Ferme-le, puis recommence depuis le jeu."
					: "Nothing changed: another Minecraft stayed open. Close it, then try again from the game.";
			case "BUSY" -> french ? "Rien n'a changé : un fichier était occupé. Ferme les autres Minecraft, puis recommence depuis le jeu."
					: "Nothing changed: a file was in use. Close any other Minecraft, then try again from the game.";
			case "MISSING" -> french ? "Rien n'a changé : un mod téléchargé a disparu ou a été modifié, peut-être par ton antivirus. Recommence depuis le jeu."
					: "Nothing changed: a downloaded mod is gone or was modified, maybe by your antivirus. Try again from the game.";
			case "DISK" -> french ? "Rien n'a changé : il n'y a plus assez de place sur le disque." : "Nothing changed: the disk is full.";
			case "INTERRUPTED" -> french ? "Le changement avait été coupé. Tes mods sont comme avant : relance le jeu pour recommencer."
					: "The change had been cut short. Your mods are back as they were: start the game to try again.";
			default -> french ? "Rien n'a changé : tes mods ont bougé entre-temps. Recommence depuis le jeu."
					: "Nothing changed: your mods moved in the meantime. Try again from the game.";
		};
	}

	/** Montre une petite fenêtre, et la renvoie, ou {@code null} si ce PC ne peut rien montrer. */
	private JFrame open(String message, boolean french, boolean undoable) {
		JFrame[] frame = new JFrame[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				frame[0] = window(message, french, undoable);
				frame[0].setLocationRelativeTo(null);
				frame[0].setVisible(true);
			});
		} catch (InterruptedException | InvocationTargetException | RuntimeException | LinkageError | AWTError e) {
			return null;
		}
		return frame[0];
	}

	private JFrame window(String message, boolean french, boolean undoable) {
		try {
			UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
		} catch (ReflectiveOperationException | UnsupportedLookAndFeelException e) {
			// L'apparence de Java suffit.
		}
		JFrame frame = new JFrame("Portcraft");
		// Pas d'étiquette : elle prendrait un nom de fichier pour une page web.
		JTextArea text = new JTextArea(message, 0, 34);
		text.setFont(UIManager.getFont("Label.font").deriveFont(14f));
		text.setLineWrap(true);
		text.setWrapStyleWord(true);
		text.setEditable(false);
		text.setFocusable(false);
		text.setOpaque(false);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
		if (undoable) {
			JButton undo = new JButton(french ? "Remettre comme avant" : "Put them back");
			undo.addActionListener(pressed -> {
				undo.setEnabled(false);
				undoing = true;
				Thread.ofPlatform().start(() -> {
					try {
						String after = undoneMessage(french);
						SwingUtilities.invokeLater(() -> {
							text.setText(after);
							// Après un échec, le joueur doit pouvoir réessayer.
							undo.setEnabled(!undone);
							undo.setVisible(!undone);
							frame.pack();
						});
					} finally {
						undoing = false;
					}
				});
			});
			buttons.add(undo);
		}
		JButton close = new JButton("OK");
		close.addActionListener(pressed -> frame.dispose());
		buttons.add(close);
		JPanel all = new JPanel(new BorderLayout(0, 16));
		all.setBorder(BorderFactory.createEmptyBorder(18, 20, 14, 20));
		all.add(text, BorderLayout.CENTER);
		all.add(buttons, BorderLayout.SOUTH);
		frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
		frame.setContentPane(all);
		frame.getRootPane().setDefaultButton(close);
		frame.setResizable(false);
		// Deux fois : la hauteur du texte n'est connue qu'une fois sa largeur fixée.
		frame.pack();
		frame.pack();
		return frame;
	}
}
