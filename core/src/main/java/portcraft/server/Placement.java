package portcraft.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;

/**
 * Pose des fichiers dans un dossier : tous, ou aucun. Ils attendent d'abord à côté ; ce qu'ils remplacent va dans la corbeille de
 * Portcraft, jamais effacé.
 */
final class Placement implements AutoCloseable {
	private static final String TRASH = "portcraft-corbeille";

	private final Path folder;
	private final List<Path> files = new ArrayList<>();
	/** Créé au premier fichier. */
	private WorkFolder waiting;

	private record Move(Path from, Path to) {
	}

	Placement(Path folder) {
		this.folder = folder.toAbsolutePath();
	}

	/** Où écrire un fichier qui portera ce nom, sur le même disque que le dossier. */
	Path add(String name) throws ServerException {
		try {
			if (waiting == null) waiting = WorkFolder.create(folder.getParent(), left -> false);
			Path file = free(waiting.path(), name);
			files.add(file);
			return file;
		} catch (IOException e) {
			throw failure(e);
		}
	}

	/** Renonce à un fichier ajouté. */
	void remove(Path file) {
		files.remove(file);
		delete(file);
	}

	/** Pose tout d'un coup. Au premier échec, remet chaque chose à sa place. Renvoie les fichiers posés. */
	List<Path> commit(Collection<Path> replaced) throws ServerException {
		Deque<Move> done = new ArrayDeque<>();
		try {
			Files.createDirectories(folder);
			for (Path old : replaced) move(old, folder.resolveSibling(TRASH), done);
			List<Path> placed = new ArrayList<>();
			for (Path file : files) placed.add(move(file, folder, done));
			return placed;
		} catch (IOException e) {
			for (Move move : done) {
				try {
					Files.move(move.to, move.from);
				} catch (IOException again) {
					e.addSuppressed(again);
				}
			}
			throw failure(e);
		}
	}

	private static Path move(Path file, Path folder, Deque<Move> done) throws IOException {
		Files.createDirectories(folder);
		Path target = free(folder, file.getFileName().toString());
		Files.move(file, target);
		// Le dernier déplacement est défait en premier.
		done.push(new Move(file, target));
		return target;
	}

	/** Ce nom, ou le même suivi d'un numéro si un autre fichier le porte déjà. */
	private static Path free(Path folder, String name) {
		int dot = name.indexOf(".jar");
		String start = dot < 0 ? name : name.substring(0, dot);
		Path file = folder.resolve(name);
		for (int i = 2; Files.exists(file); i++) file = folder.resolve(start + " (" + i + ")" + name.substring(start.length()));
		return file;
	}

	private static ServerException failure(IOException e) {
		return new ServerException(ServerException.Reason.FILES, e.toString(), e);
	}

	@Override
	public void close() {
		if (waiting != null) waiting.close();
	}

	private static void delete(Path file) {
		try {
			Files.deleteIfExists(file);
		} catch (IOException e) {
			// Un fichier d'attente de trop ne gêne rien : il est hors du dossier des mods et des plugins.
		}
	}
}
