package portcraft.server;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import portcraft.server.ServerException.Reason;

/** Tient des mondes pendant leur copie : aucun programme ne peut les ouvrir avant la fin. N'écrit rien dedans. */
final class WorldLocks implements AutoCloseable {
	/**
	 * Les verrous de mondes ouverts par ce jeu lui-même. Sous Linux et macOS, fermer un fichier rend tous les verrous que ce programme a
	 * dessus, même pris ailleurs : le jeu perdrait le sien. Ces fichiers restent donc ouverts, et resservent à l'essai suivant.
	 */
	private static final Map<Path, FileChannel> LEFT_OPEN = new HashMap<>();

	private final boolean closingUnlocks;
	private final List<FileChannel> held = new ArrayList<>();

	WorldLocks() {
		this(!System.getProperty("os.name", "").startsWith("Windows"));
	}

	/** @param closingUnlocks vrai si fermer un fichier rend aussi les verrous pris ailleurs dans ce programme */
	WorldLocks(boolean closingUnlocks) {
		this.closingUnlocks = closingUnlocks;
	}

	void take(Path world) throws ServerException {
		Path file = world.resolve(Cargo.LOCK).toAbsolutePath().normalize();
		Exception failure = null;
		synchronized (LEFT_OPEN) {
			FileChannel channel = LEFT_OPEN.remove(file);
			try {
				if (channel == null) channel = FileChannel.open(file, StandardOpenOption.WRITE);
				if (channel.tryLock() != null) {
					held.add(channel);
					return;
				}
			} catch (NoSuchFileException e) {
				// Jamais ouvert depuis qu'il a été copié ou téléchargé.
				return;
			} catch (OverlappingFileLockException e) {
				failure = e;
				if (closingUnlocks) {
					LEFT_OPEN.put(file, channel);
					channel = null;
				}
			} catch (IOException e) {
				failure = e;
			}
			if (channel != null) close(channel);
		}
		throw new ServerException(Reason.WORLD_IN_USE, world.getFileName() + " est ouvert", failure);
	}

	/** Combien de fichiers attendent que ce jeu quitte leur monde. */
	static int leftOpen() {
		synchronized (LEFT_OPEN) {
			return LEFT_OPEN.size();
		}
	}

	/** Peut servir avant la fin du travail, dès que l'original est lu. */
	@Override
	public void close() {
		held.forEach(WorldLocks::close);
		held.clear();
	}

	private static void close(FileChannel channel) {
		try {
			channel.close();
		} catch (IOException e) {
			// Rien n'y a été écrit.
		}
	}
}
