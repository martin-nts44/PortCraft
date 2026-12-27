package portcraft.server;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import portcraft.server.ServerException.Reason;

/** Les fichiers d'un monde à emporter. Tous sont repérés avant le premier octet copié : la place nécessaire est alors connue. */
final class Cargo {
	/** Tenu par le programme qui a ouvert le monde. Sous Windows, il ne se lit même pas pendant ce temps. */
	static final String LOCK = "session.lock";

	/** Ce que l'on laisse libre : un disque plein à ras bord gêne tout le PC. */
	private static final long MARGIN = 200L * 1024 * 1024;
	/** Sous cette place, plus rien ne s'écrit : un échec vient alors de là. */
	private static final long LITTLE_ROOM = 16L * 1024 * 1024;
	/** La part de l'avancement donnée à la copie ; le reste est pour {@link #flush}. */
	private static final double COPIED = 0.9;
	private static final int BLOCK = 4096;
	private static final int BUFFER = 256 * 1024;
	/** Un antivirus peut garder quelques secondes les fichiers qui viennent d'être écrits : mieux vaut attendre que tout refaire. */
	private static final long MOVE_PATIENCE = 15_000_000_000L;
	private static final long MOVE_PAUSE = 200;
	/** Un disque dur demande vingt millisecondes par fichier. Passé ce temps, le système a presque tout écrit de lui-même. */
	private static final long FLUSH_PATIENCE = 30_000_000_000L;

	private final List<String> folders = new ArrayList<>();
	private final List<Item> files = new ArrayList<>();
	private long size;
	private long room;
	private long done;

	/** @param target sa place dans la copie, avec des « / » */
	private record Item(Path source, String target, long size, FileTime time) {
	}

	/**
	 * Ajoute un dossier et tout ce qu'il contient, sauf son verrou. Un lien vers un autre dossier est refusé : le suivre sortirait du
	 * monde, et l'oublier en ferait une copie incomplète.
	 *
	 * @param target la place de ce dossier dans la copie, vide si c'est la copie elle-même
	 * @param place où ranger chaque chemin, donné depuis ce dossier. {@code null} pour le laisser de côté
	 */
	void add(Path folder, String target, UnaryOperator<String> place, Progress progress) throws IOException {
		Path root = folder.toRealPath();
		Files.walkFileTree(root, new SimpleFileVisitor<>() {
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException {
				if (directory.equals(root)) {
					if (!target.isEmpty()) folders.add(target);
					return FileVisitResult.CONTINUE;
				}
				String path = placed(directory);
				if (path == null) return FileVisitResult.SKIP_SUBTREE;
				refuseLink(directory, attributes);
				folders.add(path);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
				progress.check();
				String path = placed(file);
				if (path == null) return FileVisitResult.CONTINUE;
				refuseLink(file, attributes);
				add(file, path, attributes);
				return FileVisitResult.CONTINUE;
			}

			private String placed(Path path) {
				String relative = root.relativize(path).toString().replace(root.getFileSystem().getSeparator(), "/");
				String wanted = relative.equals(LOCK) ? null : place.apply(relative);
				return wanted == null || target.isEmpty() ? wanted : target + "/" + wanted;
			}
		});
	}

	/** Ajoute un seul fichier. */
	void add(Path file, String target) throws IOException {
		add(file, target, Files.readAttributes(file, BasicFileAttributes.class));
	}

	private void add(Path file, String target, BasicFileAttributes attributes) {
		files.add(new Item(file, target, attributes.size(), attributes.lastModifiedTime()));
		size += attributes.size();
		room += (attributes.size() + BLOCK - 1) / BLOCK * BLOCK;
	}

	/** Une jonction de Windows est à la fois un dossier et « autre chose ». */
	private static void refuseLink(Path path, BasicFileAttributes attributes) throws IOException {
		if (attributes.isSymbolicLink() || attributes.isOther()) {
			throw new ServerException(Reason.WORLD_LINKED, path.getFileName() + " est un lien vers un autre endroit");
		}
	}

	boolean has(String target) {
		return files.stream().anyMatch(file -> file.target.equals(target));
	}

	/** À appeler avant toute copie vers ce dossier, qui doit exister. */
	void requireRoom(Path folder) throws ServerException {
		requireRoom(free(folder));
	}

	/** @param free voir {@link #free} */
	void requireRoom(long free) throws ServerException {
		if (free >= 0 && free < room + MARGIN) {
			throw new ServerException(Reason.DISK_FULL, "il faut " + (room + MARGIN >> 20) + " Mo, il en reste " + (free >> 20));
		}
	}

	/** La place libre pour ce dossier, ou -1 : certains disques en réseau ne savent pas répondre. */
	private static long free(Path folder) {
		try {
			return Files.getFileStore(folder).getUsableSpace();
		} catch (IOException e) {
			return -1;
		}
	}

	/**
	 * Le vrai motif d'un échec : une annulation interrompt aussi les lectures, et un disque se remplit parfois en route. À appeler avant
	 * d'effacer une copie partielle, qui rendrait sa place au disque.
	 */
	ServerException explain(IOException failure, Path folder, Progress progress) {
		return explain(failure, free(folder), progress);
	}

	/** @param free voir {@link #free} */
	ServerException explain(IOException failure, long free, Progress progress) {
		try {
			progress.check();
		} catch (ServerException cancelled) {
			return cancelled;
		}
		if (failure instanceof ServerException known) return known;
		boolean full = done > 0 && free >= 0 && free < Math.max(LITTLE_ROOM, Math.min(room - done, MARGIN));
		return new ServerException(full ? Reason.DISK_FULL : Reason.FILES, failure.toString(), failure);
	}

	/** Copie tout dans un dossier vide, avec les dates des fichiers. */
	void copy(Path to, Progress progress) throws IOException {
		for (String folder : folders) Files.createDirectories(to.resolve(folder));
		for (Item item : files) {
			Path file = to.resolve(item.target);
			Files.createDirectories(file.getParent());
			try (OutputStream out = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
				pour(item, out, COPIED, progress);
			}
			Files.setLastModifiedTime(file, item.time);
		}
	}

	/**
	 * Attend que tout ce dossier soit vraiment sur le disque. Le système dit « copié » bien avant : après une coupure de courant, il
	 * resterait des fichiers du bon nom et de la bonne taille, mais vides. En une seule fois, à la fin : sur un disque dur, c'est trois
	 * fois plus rapide que fichier par fichier.
	 */
	static void flush(Path folder, Progress progress) throws IOException {
		List<Path> all = new ArrayList<>();
		Files.walkFileTree(folder, new SimpleFileVisitor<>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
				all.add(file);
				return FileVisitResult.CONTINUE;
			}
		});
		all.sort(Comparator.comparing(Cargo::isSecondary));
		long start = System.nanoTime();
		for (int i = 0; i < all.size(); i++) {
			progress.check();
			if (isSecondary(all.get(i)) && System.nanoTime() - start > FLUSH_PATIENCE) break;
			try (FileChannel file = writable(all.get(i))) {
				if (file != null) file.force(true);
			}
			progress.part(COPIED + (1 - COPIED) * (i + 1) / all.size());
		}
		progress.part(1);
	}

	/** Statistiques, progrès et exemplaires de rechange : un gros serveur en a des milliers, et le jeu sait s'en passer. */
	private static boolean isSecondary(Path file) {
		String name = file.getFileName().toString();
		return name.endsWith(".json") || name.endsWith(".dat_old");
	}

	/** {@code null} si un antivirus garde ce fichier pour lui : il finira sur le disque un peu plus tard, et la copie n'est pas ratée. */
	private static FileChannel writable(Path file) {
		try {
			return FileChannel.open(file, StandardOpenOption.WRITE);
		} catch (IOException e) {
			return null;
		}
	}

	/** Range tout dans une archive neuve, sans limite de taille : Java passe de lui-même au format des très gros fichiers. */
	void zip(Path to, Progress progress) throws IOException {
		try (FileChannel channel = FileChannel.open(to, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
				ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(Channels.newOutputStream(channel), BUFFER))) {
			// Les terrains sont déjà compressés : insister coûterait du temps pour presque rien.
			out.setLevel(Deflater.BEST_SPEED);
			for (String folder : folders) {
				out.putNextEntry(new ZipEntry(folder + "/"));
				out.closeEntry();
			}
			for (Item item : files) {
				ZipEntry entry = new ZipEntry(item.target);
				entry.setLastModifiedTime(item.time);
				out.putNextEntry(entry);
				pour(item, out, 1, progress);
				out.closeEntry();
			}
			out.finish();
			out.flush();
			channel.force(true);
		}
	}

	/** @param share la part de l'avancement que fait cette copie */
	private void pour(Item item, OutputStream out, double share, Progress progress) throws IOException {
		byte[] buffer = new byte[(int) Math.clamp(item.size, 1, BUFFER)];
		long copied = 0;
		try (InputStream in = Files.newInputStream(item.source, LinkOption.NOFOLLOW_LINKS)) {
			for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
				progress.check();
				out.write(buffer, 0, read);
				copied += read;
				done += read;
				progress.part(share * done / Math.max(1, size));
			}
		}
		if (copied != item.size) throw new IOException(item.source.getFileName() + " a changé pendant la copie");
	}

	/** Ce que contient directement ce dossier, ou rien s'il n'existe pas. */
	static List<Path> children(Path folder) throws IOException {
		List<Path> all = new ArrayList<>();
		if (!Files.isDirectory(folder)) return all;
		try (DirectoryStream<Path> found = Files.newDirectoryStream(folder)) {
			for (Path one : found) all.add(one);
		} catch (DirectoryIteratorException e) {
			throw e.getCause();
		}
		return all;
	}

	/** Donne son vrai nom à un travail terminé, d'un seul coup. Ne remplace jamais rien. */
	static void place(Path finished, Path destination, Progress progress) throws IOException {
		long start = System.nanoTime();
		while (true) {
			progress.check();
			if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) throw new IOException(destination.getFileName() + " existe déjà");
			try {
				Files.move(finished, destination, StandardCopyOption.ATOMIC_MOVE);
				return;
			} catch (IOException e) {
				if (System.nanoTime() - start > MOVE_PATIENCE) throw e;
			}
			try {
				Thread.sleep(MOVE_PAUSE);
			} catch (InterruptedException e) {
				// Le prochain tour y verra une annulation.
				Thread.currentThread().interrupt();
			}
		}
	}
}
