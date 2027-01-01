package portcraft.mods;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import portcraft.agent.ModSwap;
import portcraft.mods.ModChange.Action;
import portcraft.mods.ModPlan.Left;
import portcraft.mods.ModPlan.Move;
import portcraft.mods.ModPlan.Problem;
import portcraft.mods.ModPlan.Why;
import portcraft.server.ModCatalog;
import portcraft.server.ServerException;

/**
 * Ce que Portcraft a changé dans les mods de ce joueur, pour quel ami, et de quoi tout remettre. Se lit dans les plans et les résultats que
 * laisse {@link ModSwap}. Lit et écrit des fichiers : hors du fil du jeu.
 */
public final class ModJournal {
	public enum State {
		/** Portcraft n'a rien changé. */
		NONE,
		/** Les mods ont été changés pour un ami. */
		DONE,
		/** Les mods ont été remis comme avant. */
		UNDONE,
		/** Rien n'a changé : {@link #cause} dit pourquoi. */
		NOT_DONE,
		/** Le programme qui doit changer les mods attend encore que tous les Minecraft soient fermés. */
		WAITING,
		/** Le programme qui devait changer les mods n'a pas tourné : le lanceur l'a peut-être arrêté. */
		NOT_RUN,
		/** Le changement a été coupé, et des mods ne sont pas à leur place : {@link #retry} les y met. */
		HALF_DONE
	}

	/** Pourquoi rien n'a changé. */
	public enum Cause {
		NONE,
		/** Le jeu ne s'est pas fermé. */
		GAME_OPEN,
		/** Un autre Minecraft est resté ouvert. */
		OTHER_GAME,
		/** Les mods ont bougé entre la préparation et la fin du jeu. */
		CHANGED,
		/** Un mod téléchargé a disparu ou a été modifié, peut-être par un antivirus. */
		MISSING,
		/** Un fichier est resté occupé. */
		BUSY,
		DISK,
		/** Le programme a été arrêté au milieu ; tout a été remis. */
		INTERRUPTED,
		/** Un autre changement a été demandé ensuite. */
		REPLACED,
		/** Le joueur y a renoncé avant de fermer son jeu. */
		CANCELLED
	}

	/** Un plan et ce qu'il est devenu. */
	private record Entry(Path plan, int number, Path mods, String friend, String loader, List<Move> moves, Set<Integer> undoes, List<Left> left, State state,
			Cause cause, List<String> lost) {
	}

	/**
	 * Un fichier suivi d'un changement à l'autre.
	 *
	 * @param first son premier déplacement, qui dit où il était au départ
	 * @param here où il doit être maintenant
	 */
	private record Track(Move first, Path here) {
		boolean added(Path mods) {
			return !first.from().getParent().equals(mods);
		}

		boolean at(Path file) throws ServerException {
			return is(file, first.size(), first.sha512());
		}
	}

	private static final String SEEN = ".vu";
	/** Le numéro et l'heure de départ du programme chargé de ce plan. */
	private static final String RUNNING = ".programme";
	private static final String DISABLED = ".disabled";
	/** Un verrou par dossier de travail, tenu jusqu'à la fin du jeu, qui le rend même s'il plante. */
	private static final Map<Path, FileChannel> PLAYING = new ConcurrentHashMap<>();

	private final Path work;
	private final List<Entry> entries;
	/** Les changements en place, du plus ancien au plus récent. */
	private final List<Entry> active;
	/** Vrai si un plan n'a pas pu être lu : il manque peut-être un changement à cette histoire. */
	private boolean damaged;

	private ModJournal(Path work, List<Entry> entries) {
		this.work = work;
		this.entries = entries;
		Set<Integer> undone = new HashSet<>();
		for (Entry entry : entries) if (entry.state == State.UNDONE) undone.addAll(entry.undoes);
		active = entries.stream().filter(entry -> entry.state == State.DONE && !undone.contains(entry.number)).toList();
	}

	/**
	 * À appeler une fois, au lancement du jeu : dit au programme séparé que ce jeu emploie ces mods. Sa petite fenêtre se cache alors, jusqu'à
	 * {@link #gameReady} ; et il attendra la fin de tous les jeux ouverts avant de toucher à leurs fichiers. Rend la main aussitôt.
	 */
	public static void gameStarted(Path work) {
		Thread.ofPlatform().daemon().name("portcraft-verrou").start(() -> {
			try {
				// Ce programme regarde un court instant, chaque seconde, si un jeu est ouvert. S'il travaille, il peut garder le verrou longtemps.
				for (int i = 0; !PLAYING.containsKey(work); i++) {
					FileChannel lock = ModSwap.lock(work, true);
					if (lock != null) PLAYING.put(work, lock);
					else Thread.sleep(i < 100 ? 50 : 1000);
				}
			} catch (InterruptedException e) {
				// Le jeu se ferme déjà.
			}
		});
	}

	/** À appeler une fois, quand le jeu a fini de démarrer : la petite fenêtre du programme séparé n'a plus rien à dire. Écrit un fichier. */
	public static void gameReady(Path work) {
		try {
			ModSwap.started(work);
		} catch (IOException e) {
			// La fenêtre reviendra quand le jeu se fermera, et le joueur la fermera lui-même.
		}
	}

	/** Où en sont les mods de ce joueur. Jamais {@code null}. */
	public static ModJournal last(Path work) {
		List<Entry> entries = new ArrayList<>();
		boolean damaged = false;
		for (Path plan : plans(work)) {
			try {
				entries.add(read(plan));
			} catch (IOException | RuntimeException e) {
				// Un plan abîmé n'empêche pas de lire les autres. Il se lira peut-être mieux la prochaine fois.
				damaged = true;
			}
		}
		ModJournal journal = new ModJournal(work, entries);
		journal.damaged = damaged;
		return journal;
	}

	/** Les plans gardés, dans l'ordre. */
	private static List<Path> plans(Path work) {
		List<Path> plans = new ArrayList<>();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(ModSwap.plan(work, 1).getParent(), "*" + ModSwap.PLAN)) {
			for (Path file : files) if (file.getFileName().toString().matches("\\d{1,9}\\" + ModSwap.PLAN)) plans.add(file);
		} catch (IOException | DirectoryIteratorException e) {
			// Rien n'a encore été changé.
		}
		plans.sort(Comparator.comparingInt(ModSwap::number));
		return plans;
	}

	private static ServerException halfDone() {
		return new ServerException(ServerException.Reason.MODS_HALF_DONE, "un changement coupé attend d'être fini");
	}

	/** Le numéro du prochain plan. Retire au passage les plans qui ne servent plus à rien. */
	static int next(Path work) throws ServerException {
		List<Path> plans = plans(work);
		if (plans.isEmpty()) return 1;
		ModJournal journal = last(work);
		if (journal.mustFinish()) throw halfDone();
		Path newest = plans.removeLast();
		if (!journal.isOpen() && !journal.damaged) {
			for (Path old : plans) {
				for (String end : List.of(ModSwap.PLAN, ModSwap.STEPS, ModSwap.RESULT, SEEN, RUNNING)) {
					try {
						Files.deleteIfExists(ModSwap.sibling(old, end));
					} catch (IOException e) {
						// Une note de trop ne gêne rien.
					}
				}
			}
		}
		return ModSwap.number(newest) + 1;
	}

	/** Note quel programme s'occupe de ce plan : au prochain lancement du jeu, on saura s'il attend encore ou s'il a été arrêté. */
	static void running(Path plan, ProcessHandle program) {
		try {
			ModSwap.write(ModSwap.sibling(plan, RUNNING), List.<String[]>of(new String[] { Long.toString(program.pid()), Long.toString(start(program)) }));
		} catch (IOException e) {
			// Sans cette note, un programme qui attend passera pour arrêté.
		}
	}

	private static long start(ProcessHandle program) {
		return program.info().startInstant().map(Instant::toEpochMilli).orElse(0L);
	}

	private static boolean isRunning(Path plan) {
		try {
			String[] note = ModSwap.read(ModSwap.sibling(plan, RUNNING)).getFirst();
			long start = Long.parseLong(note[1]);
			// Windows réutilise les numéros : l'heure de départ doit aussi correspondre.
			return ProcessHandle.of(Long.parseLong(note[0])).filter(program -> program.isAlive() && start(program) == start).isPresent();
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	private static Entry read(Path plan) throws IOException {
		Map<String, String> head = new LinkedHashMap<>();
		List<Move> moves = new ArrayList<>();
		Set<Integer> undoes = new LinkedHashSet<>();
		List<Left> left = new ArrayList<>();
		for (String[] line : ModSwap.read(plan)) {
			switch (line[0]) {
				case "move" -> moves.add(new Move(Action.valueOf(line[1]), line[2], line[3], Path.of(line[6]), Path.of(line[7]), Long.parseLong(line[4]), line[5]));
				case "undoes" -> {
					for (int i = 1; i < line.length; i++) undoes.add(Integer.parseInt(line[i]));
				}
				case "left" -> left.add(new Left(line[1], Why.valueOf(line[2])));
				default -> head.put(line[0], line[1]);
			}
		}
		String[] result = ModSwap.result(plan);
		String step;
		try {
			step = ModSwap.step(plan);
		} catch (IOException e) {
			// Dans le doute, ce plan reste à reprendre : rien d'autre ne doit commencer.
			step = "?";
		}
		State done = undoes.isEmpty() ? State.DONE : State.UNDONE;
		State state;
		Cause cause = Cause.NONE;
		List<String> lost = List.of();
		// Un changement déjà commencé puis coupé reste à finir, même si un programme s'en occupe : rien d'autre ne doit passer avant.
		if (result == null) state = step.isEmpty() ? isRunning(plan) ? State.WAITING : State.NOT_RUN : step.equals(ModSwap.PLACED) ? done : State.HALF_DONE;
		else {
			state = result[0].equals(ModSwap.DONE) ? done : result[0].equals(ModSwap.BROKEN) ? State.HALF_DONE : State.NOT_DONE;
			if (!result[1].isEmpty()) cause = Cause.valueOf(result[1]);
			lost = List.of(result).subList(3, result.length);
		}
		return new Entry(plan, ModSwap.number(plan), Path.of(head.get("mods")), head.get("friend"), head.get("loader"), List.copyOf(moves), undoes, List.copyOf(left),
				state, cause, lost);
	}

	private Entry newest() {
		return entries.isEmpty() ? null : entries.getLast();
	}

	/** Ce qu'est devenu le dernier changement demandé. */
	public State state() {
		return entries.isEmpty() ? State.NONE : newest().state;
	}

	public Cause cause() {
		return entries.isEmpty() ? Cause.NONE : newest().cause;
	}

	/** Le nom de l'ami du dernier changement demandé, ou une chaîne vide. */
	public String friend() {
		return entries.isEmpty() ? "" : newest().friend;
	}

	/** Les fichiers du dernier changement demandé. */
	public List<Move> moves() {
		return entries.isEmpty() ? List.of() : newest().moves;
	}

	/** Après un retour en arrière : ce qui n'a pas été remis, et pourquoi. */
	public List<Left> left() {
		return entries.isEmpty() ? List.of() : newest().left;
	}

	/**
	 * Pour {@link State#HALF_DONE} : les mods qui ne sont pas à leur place. Pour {@link State#NOT_DONE} : ceux que le joueur ou son lanceur a
	 * changés pendant une coupure, et que Portcraft a laissés tels quels.
	 */
	public List<String> lost() {
		return entries.isEmpty() ? List.of() : newest().lost;
	}

	/** Vrai tant que le joueur n'a pas vu le dernier résultat. Un changement coupé reste à montrer à chaque lancement, jusqu'à ce qu'il soit fini. */
	public boolean isNew() {
		if (entries.isEmpty() || newest().cause == Cause.CANCELLED || state() == State.WAITING) return false;
		return mustFinish() || !Files.exists(ModSwap.sibling(newest().plan, SEEN));
	}

	/** Vrai si un changement a été coupé au milieu : aucun autre n'est possible, ni aucun retour en arrière, avant {@link #retry}. */
	boolean mustFinish() {
		return state() == State.HALF_DONE;
	}

	/** Les empreintes des fichiers dont un changement en place, ou encore à refaire, a besoin. {@code null} s'il est impossible de le savoir. */
	Set<String> needed() {
		if (damaged || mustFinish()) return null;
		List<Entry> kept = new ArrayList<>(active);
		if (isNew() || state() == State.WAITING) kept.add(newest());
		Set<String> needed = new HashSet<>();
		for (Entry entry : kept) for (Move move : entry.moves) needed.add(move.sha512());
		return needed;
	}

	/** Le joueur a vu le dernier résultat : ne plus le lui montrer. Sans effet sur un changement coupé. */
	public void seen() {
		if (!isNew() || mustFinish()) return;
		try {
			Files.createFile(ModSwap.sibling(newest().plan, SEEN));
		} catch (IOException e) {
			// Il le verra une fois de plus.
		}
	}

	/**
	 * Efface pour de bon les fichiers que le dernier changement a éteints, s'ils sont toujours tels qu'il les a laissés. Il n'y a ensuite plus de retour
	 * en arrière possible.
	 */
	public void dropReplaced() {
		if (state() != State.DONE) return;
		for (Move move : newest().moves) {
			if (!ModPlan.isDisabled(move.to().getFileName().toString())) continue;
			try {
				if (is(move.to(), move.size(), move.sha512())) Files.delete(move.to());
			} catch (IOException e) {
				// Éteint, il ne gêne rien.
			}
		}
	}

	/** Vrai tant que des mods sont changés pour un ami : {@link #undo} les remet comme avant, une fois fini un changement coupé. */
	public boolean isOpen() {
		return !active.isEmpty();
	}

	/** Les amis pour qui les mods sont changés en ce moment. */
	public List<String> friends() {
		return active.stream().map(Entry::friend).filter(friend -> !friend.isEmpty()).distinct().toList();
	}

	/** Les mods changés pour un ami qui ne sont plus dans l'état prévu : le lanceur les a sans doute remis lui-même. */
	public List<String> undoneByLauncher() throws ServerException {
		List<String> names = new ArrayList<>();
		for (Track track : tracks()) {
			Path original = track.first.from();
			// Notre copie éteinte peut être encore là, à côté du mod que le lanceur a remis.
			boolean back = !ModPlan.isDisabled(original.getFileName().toString()) && original.getParent().equals(active.getFirst().mods) && track.at(original);
			if ((back || !track.at(track.here)) && !names.contains(track.first.name())) names.add(track.first.name());
		}
		return names;
	}

	/**
	 * De quoi tout remettre comme avant le premier changement encore en place, même si le joueur a touché à ses mods depuis. Ce qui casserait
	 * le jeu ou écraserait un fichier est laissé tel quel, et {@link ModPlan#left} le dit.
	 *
	 * @param provided voir {@link ModPlan#of} : le jeu a pu être mis à jour depuis
	 */
	public ModPlan undo(Map<String, String> provided) throws ServerException {
		if (mustFinish()) throw halfDone();
		if (active.isEmpty()) throw new ServerException(ServerException.Reason.FILES, "aucun changement à défaire");
		Entry first = active.getFirst();
		Path mods = first.mods;
		List<Move> moves = new ArrayList<>();
		List<Left> left = new ArrayList<>();
		for (Track track : tracks()) {
			boolean added = track.added(mods);
			Path here = track.here;
			if (!track.at(here)) {
				Path twin = twin(here);
				boolean toggled = track.at(twin);
				if (!added) {
					// Le joueur ou son lanceur l'a déjà remis.
					if (!toggled && !track.at(track.first.from())) left.add(new Left(track.first.name(), exists(here) ? Why.CHANGED : Why.GONE));
					continue;
				}
				if (!toggled) {
					// Un mod ajouté qui n'est plus là, c'est déjà comme avant.
					if (exists(here)) left.add(new Left(track.first.name(), Why.CHANGED));
					continue;
				}
				here = twin;
			} else if (!added && track.at(track.first.from())) continue;
			Path back = added ? free(track.first.from(), moves) : track.first.from();
			moves.add(new Move(track.first.action(), track.first.id(), track.first.name(), here, back, track.first.size(), track.first.sha512()));
		}
		keepOne(moves, left);
		keepWhatIsTaken(moves, left);
		keepWhatIsNeeded(mods, first.loader, provided, moves, left);
		return ModPlan.undo(mods, String.join(", ", friends()), first.loader, moves, active.stream().map(Entry::number).toList(), left);
	}

	/**
	 * Ce qu'il reste à faire après un échec : finir un changement coupé, ou refaire celui qui n'a pas eu lieu, à partir du dossier tel qu'il est.
	 *
	 * @param provided voir {@link ModPlan#of} : le jeu a pu être mis à jour depuis
	 */
	public ModPlan retry(Map<String, String> provided) throws ServerException {
		Entry entry = newest();
		if (entry == null) throw new ServerException(ServerException.Reason.FILES, "aucun changement à refaire");
		if (entry.state == State.HALF_DONE) return ModPlan.resume(entry.plan, entry.mods, entry.friend, entry.loader, entry.moves);
		if (!entry.undoes.isEmpty()) return undo(provided);
		Map<String, ModChange> changes = new LinkedHashMap<>();
		for (Move move : entry.moves) {
			boolean arrives = !move.from().getParent().equals(entry.mods);
			// Le fichier contrôlé au téléchargement, et aucun autre : un antivirus ou un programme a pu y toucher depuis.
			if (arrives && !is(move.from(), move.size(), move.sha512())) {
				throw new ServerException(ServerException.Reason.CHECKSUM_MISMATCH, move.from().getFileName() + " a changé ou manque : à télécharger de nouveau");
			}
			ModChange other = changes.get(move.id());
			Path mine = arrives ? other == null ? null : other.mine() : move.from();
			Path ready = arrives ? move.from() : other == null ? null : other.ready();
			Action action = ready == null ? move.action() == Action.REPLACE ? Action.DISABLE : move.action() : mine == null ? Action.INSTALL : Action.REPLACE;
			changes.put(move.id(), new ModChange(action, move.id(), move.name(), mine, ready));
		}
		return ModPlan.of(List.copyOf(changes.values()), entry.mods, entry.friend, entry.loader, provided);
	}

	/** Suit chaque fichier d'un changement à l'autre, même si le joueur ou son lanceur l'a remis entre deux. */
	private List<Track> tracks() {
		List<Track> tracks = new ArrayList<>();
		for (Entry entry : active) {
			for (Move move : entry.moves) {
				Track known = tracks.stream().filter(track -> track.first.sha512().equals(move.sha512()) && (track.here.equals(move.from())
						|| twin(track.here).equals(move.from()) || track.first.from().equals(move.from()) || track.here.equals(move.to()))).findFirst().orElse(null);
				if (known == null) tracks.add(new Track(move, move.to()));
				else tracks.set(tracks.indexOf(known), new Track(known.first, move.to()));
			}
		}
		tracks.removeIf(track -> track.here.equals(track.first.from()));
		return tracks;
	}

	/** Un seul fichier par départ et par arrivée : un doublon ferait échouer tout le retour, à chaque essai. Le plus récent l'emporte. */
	private static void keepOne(List<Move> moves, List<Left> left) {
		List<Move> kept = new ArrayList<>();
		for (Move move : List.copyOf(moves).reversed()) {
			if (kept.stream().anyMatch(other -> other.from().equals(move.from()))) left.add(new Left(move.name(), Why.GONE));
			else if (kept.stream().anyMatch(other -> other.to().equals(move.to()))) left.add(new Left(move.name(), Why.TAKEN));
			else kept.addFirst(move);
		}
		moves.clear();
		moves.addAll(kept);
	}

	/** Une place prise par un fichier que ce plan ne déplace pas reste à son nouvel occupant. */
	private static void keepWhatIsTaken(List<Move> moves, List<Left> left) {
		boolean again = true;
		while (again) {
			Set<Path> leaving = new HashSet<>();
			for (Move move : moves) leaving.add(move.from());
			again = moves.removeIf(move -> {
				boolean taken = exists(move.to()) && !leaving.contains(move.to());
				if (taken) left.add(new Left(move.name(), Why.TAKEN));
				return taken;
			});
		}
	}

	/** Un mod que le joueur a ajouté depuis peut avoir besoin de ce que l'on voulait retirer, et un ancien ne plus aller avec un jeu mis à jour. */
	private static void keepWhatIsNeeded(Path mods, String loader, Map<String, String> provided, List<Move> moves, List<Left> left) throws ServerException {
		for (List<Problem> problems; !moves.isEmpty() && !(problems = ModPlan.clashes(mods, moves, loader, provided)).isEmpty();) {
			Problem problem = problems.getFirst();
			Set<String> kept = new HashSet<>();
			for (Move move : moves) if (move.from().getParent().equals(mods) && ModPlan.read(move.from(), loader).has(problem.other())) kept.add(move.id());
			if (kept.isEmpty()) {
				for (Move move : moves) if (move.to().getParent().equals(mods) && ModPlan.read(move.from(), loader).has(problem.id())) kept.add(move.id());
			}
			// Sans coupable connu, ne toucher à rien est toujours sûr.
			List<Move> dropped = moves.stream().filter(move -> kept.isEmpty() || kept.contains(move.id())).toList();
			moves.removeAll(dropped);
			dropped.stream().map(Move::name).distinct().forEach(name -> left.add(new Left(name, Why.NEEDED)));
		}
	}

	/** Dans le dossier d'attente, un autre fichier peut porter ce nom depuis. */
	private static Path free(Path file, List<Move> moves) {
		String name = file.getFileName().toString();
		int dot = name.length() - ".jar".length();
		Path free = file;
		for (int i = 2;; i++) {
			Path wanted = free;
			if (!exists(wanted) && moves.stream().noneMatch(move -> move.to().equals(wanted))) return free;
			free = file.resolveSibling(name.substring(0, dot) + " (" + i + ")" + name.substring(dot));
		}
	}

	/** Le même fichier, activé s'il était mis de côté, et l'inverse. */
	private static Path twin(Path file) {
		String name = file.getFileName().toString();
		return file.resolveSibling(ModPlan.isDisabled(name) ? name.substring(0, name.length() - DISABLED.length()) : name + DISABLED);
	}

	private static boolean is(Path file, long size, String hash) throws ServerException {
		try {
			return Files.isRegularFile(file) && Files.size(file) == size && ModCatalog.hash(file).equals(hash);
		} catch (IOException e) {
			throw ModPlan.failure(file, e);
		}
	}

	private static boolean exists(Path file) {
		return Files.exists(file, LinkOption.NOFOLLOW_LINKS);
	}
}
