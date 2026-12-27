package portcraft.mods;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import portcraft.agent.ModSwap;
import portcraft.server.ModCatalog;

/**
 * Le ménage du dossier où attendent les mods reçus pour un ami, avant d'être posés et après avoir été retirés. Portcraft note ce qu'il y met,
 * pour ne jamais effacer autre chose : un fichier inconnu, renommé ou modifié reste là.
 */
public final class WaitingFiles {
	private static final String LIST = "recus.txt";
	/** Le même ami rejoue souvent dans la semaine : inutile de tout reprendre. */
	private static final Duration LIFE = Duration.ofDays(7);
	/** Un téléchargement coupé avec le jeu, qui n'a jamais eu son vrai nom. */
	private static final Pattern PARTIAL = Pattern.compile("(?:telechargement|portcraft)-\\d+\\.part");

	/** @param used la dernière fois que ce fichier a servi */
	private record Received(String sha512, long size, String name, Instant used) {
		Received usedAt(Instant now) {
			return new Received(sha512, size, name, now);
		}

		/** Vrai si ce nom est le sien, ou celui que lui a donné un retour en arrière ou un ménage raté. */
		boolean named(String other) {
			String start = name.substring(0, name.length() - ".jar".length());
			return Pattern.compile(Pattern.quote(start) + "(?: \\(\\d+\\))?\\.jar(?:\\.portcraft-\\d+(?:\\.part)?)?", Pattern.CASE_INSENSITIVE).matcher(other).matches();
		}
	}

	private WaitingFiles() {
	}

	/** Portcraft vient de mettre ce fichier dans son dossier d'attente, ou de le reprendre. */
	static void note(Path file, String sha512) {
		note(file, sha512, Instant.now());
	}

	static synchronized void note(Path file, String sha512, Instant now) {
		try {
			String name = file.getFileName().toString();
			List<Received> all = read(file.getParent());
			all.removeIf(each -> each.sha512.equals(sha512) && each.name.equals(name));
			all.add(new Received(sha512, Files.size(file), name, now));
			write(file.getParent(), all);
		} catch (IOException e) {
			// Sans cette note, le fichier restera là pour toujours : cela ne gêne rien.
		}
	}

	/**
	 * Efface ce que Portcraft a reçu, qui n'a pas servi depuis une semaine, et dont aucun changement encore en place n'a besoin.
	 *
	 * @param work dossier de Portcraft pour les mods d'un ami
	 */
	public static void cleanUp(Path work) {
		cleanUp(work, Instant.now());
	}

	static synchronized void cleanUp(Path work, Instant now) {
		Path folder = ModPlan.waiting(work);
		if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) return;
		Set<String> needed = ModJournal.last(work).needed();
		if (needed == null) return;
		try {
			List<Received> before = read(folder);
			List<Received> after = new ArrayList<>();
			for (Received each : before) {
				if (needed.contains(each.sha512)) after.add(each.usedAt(now));
				else if (each.used.isAfter(now.minus(LIFE)) || !delete(folder, each)) after.add(each);
			}
			if (!after.equals(before)) write(folder, after);
			for (Path file : files(folder)) {
				if (PARTIAL.matcher(file.getFileName().toString()).matches() && Files.getLastModifiedTime(file).toInstant().isBefore(now.minus(LIFE))) Files.delete(file);
			}
		} catch (IOException e) {
			// Le prochain lancement réessaiera.
		}
	}

	/** Efface ce fichier s'il est resté tel que reçu. Renvoie faux s'il faut réessayer plus tard. */
	private static boolean delete(Path folder, Received received) throws IOException {
		boolean done = true;
		for (Path file : files(folder)) {
			try {
				if (!received.named(file.getFileName().toString()) || Files.size(file) != received.size || !ModCatalog.hash(file).equals(received.sha512)) continue;
				Files.delete(file);
			} catch (IOException e) {
				// Occupé, ou protégé.
				done = false;
			}
		}
		return done;
	}

	private static List<Path> files(Path folder) throws IOException {
		List<Path> all = new ArrayList<>();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
			for (Path file : files) if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) all.add(file);
		} catch (DirectoryIteratorException e) {
			throw e.getCause();
		}
		return all;
	}

	private static List<Received> read(Path folder) throws IOException {
		List<Received> all = new ArrayList<>();
		try {
			for (String[] line : ModSwap.read(folder.resolve(LIST))) {
				if (line.length < 4 || !line[1].matches("\\d{1,12}") || !line[3].matches("\\d{1,15}") || !line[2].endsWith(".jar")) continue;
				all.add(new Received(line[0], Long.parseLong(line[1]), line[2], Instant.ofEpochMilli(Long.parseLong(line[3]))));
			}
		} catch (NoSuchFileException e) {
			// Rien n'a encore été reçu.
		}
		return all;
	}

	private static void write(Path folder, List<Received> all) throws IOException {
		List<String[]> lines = new ArrayList<>();
		for (Received each : all) lines.add(new String[] { each.sha512, Long.toString(each.size), each.name, Long.toString(each.used.toEpochMilli()) });
		ModSwap.write(folder.resolve(LIST), lines);
	}
}
