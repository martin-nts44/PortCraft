package portcraft.server;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Un dossier que Portcraft remplit avant de le mettre à sa place. Un verrou, tenu sur un fichier voisin, dit qu'il sert encore. Si le jeu
 * se ferme ou plante, le système rend ce verrou : le ménage suivant sait alors que le dossier est abandonné, même si un autre jeu ouvert
 * travaille au même endroit.
 */
final class WorkFolder implements AutoCloseable {
	/** Aucun dossier définitif ne doit commencer ainsi : le ménage le prendrait pour un reste. */
	static final String START = "portcraft-attente-";
	private static final Pattern NAME = Pattern.compile(START + "[0-9a-f]{8}");
	private static final String LOCK = ".verrou";
	/** Entre la création du fichier et la prise du verrou, un autre jeu pourrait croire ce fichier oublié. */
	private static final Duration YOUNG = Duration.ofMinutes(1);

	private final Path parent;
	private final Path path;
	private final Path lockFile;
	private final FileChannel lock;

	private WorkFolder(Path parent, Path path, Path lockFile, FileChannel lock) {
		this.parent = parent;
		this.path = path;
		this.lockFile = lockFile;
		this.lock = lock;
	}

	/**
	 * Un dossier vide et neuf. Ceux qu'une coupure a laissés au même endroit sont retirés au passage.
	 *
	 * @param spared voir {@link #cleanUp}
	 */
	static WorkFolder create(Path parent, Predicate<Path> spared) throws IOException {
		Files.createDirectories(parent);
		cleanUp(parent, spared);
		Path path = parent.resolve(START + String.format("%08x", ThreadLocalRandom.current().nextInt()));
		Path lockFile = lockOf(path);
		FileChannel lock = FileChannel.open(lockFile, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
		try {
			lock(lock);
			// Le dossier n'existe jamais sans son verrou : le trouver seul veut dire qu'il est abandonné.
			Files.createDirectory(path);
			return new WorkFolder(parent, path, lockFile, lock);
		} catch (IOException | RuntimeException e) {
			lock.close();
			Files.deleteIfExists(lockFile);
			throw e;
		}
	}

	private static void lock(FileChannel channel) {
		try {
			channel.tryLock();
		} catch (IOException e) {
			// Certains disques réseau n'ont pas de verrous. Le ménage n'en obtiendra pas non plus, et ne touchera donc à rien.
		}
	}

	private static Path lockOf(Path folder) {
		return folder.resolveSibling(folder.getFileName() + LOCK);
	}

	Path path() {
		return path;
	}

	/** Donne son vrai nom au dossier rempli, d'un seul coup. Échoue si ce nom est déjà pris. */
	void place(Path destination, Progress progress) throws IOException {
		Cargo.place(path, destination, progress);
	}

	/** Retire le dossier s'il n'a pas été mis à sa place. */
	@Override
	public void close() {
		Setup.discard(parent, path);
		try {
			lock.close();
			Files.deleteIfExists(lockFile);
		} catch (IOException e) {
			// Un petit fichier vide de trop : le prochain ménage le retirera.
		}
	}

	/** Vrai si un jeu ouvert travaille encore sous ce nom provisoire. */
	static boolean inUse(Path parent, String name) {
		if (!NAME.matcher(name).matches()) return false;
		try (FileChannel lock = FileChannel.open(lockOf(parent.resolve(name)), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
			return lock.tryLock() == null;
		} catch (NoSuchFileException e) {
			return false;
		} catch (IOException | OverlappingFileLockException e) {
			return true;
		}
	}

	/**
	 * Retire de ce dossier ce que des créations interrompues y ont laissé. Ne touche qu'aux noms donnés ici, et jamais à ce qui sert encore.
	 *
	 * @param spared vrai pour un dossier à garder quoi qu'il arrive
	 */
	static void cleanUp(Path parent, Predicate<Path> spared) {
		Set<String> names = new TreeSet<>();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(parent, START + "*")) {
			for (Path file : files) {
				String name = file.getFileName().toString();
				if (name.endsWith(LOCK)) name = name.substring(0, name.length() - LOCK.length());
				if (NAME.matcher(name).matches()) names.add(name);
			}
		} catch (IOException | DirectoryIteratorException e) {
			// Dossier absent ou illisible : rien à retirer.
			return;
		}
		for (String name : names) {
			try {
				if (!spared.test(parent.resolve(name))) removeAbandoned(parent, parent.resolve(name));
			} catch (IOException | OverlappingFileLockException e) {
				// En cours d'usage, ici ou dans un autre jeu. Sinon, le prochain ménage réessaiera.
			}
		}
	}

	/** Vrai si un monde de ce dossier a déjà été ouvert par un jeu ou un serveur : ce fichier-là n'est jamais copié avec un monde. */
	private static boolean played(Path folder) throws IOException {
		if (Files.exists(folder.resolve(Cargo.LOCK), LinkOption.NOFOLLOW_LINKS)) return true;
		for (Path inside : Cargo.children(folder)) if (Files.exists(inside.resolve(Cargo.LOCK), LinkOption.NOFOLLOW_LINKS)) return true;
		return false;
	}

	private static void removeAbandoned(Path parent, Path folder) throws IOException {
		Path lockFile = lockOf(folder);
		if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)
				&& (Files.exists(folder, LinkOption.NOFOLLOW_LINKS) || Files.getLastModifiedTime(lockFile).toInstant().isAfter(Instant.now().minus(YOUNG)))) {
			return;
		}
		if (Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS) && played(folder)) return;
		try (FileChannel lock = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
			if (lock.tryLock() == null) return;
			Setup.discard(parent, folder);
		}
		Files.deleteIfExists(lockFile);
	}
}
