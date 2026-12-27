package portcraft.core;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Met un fichier fini à la place d'un autre, d'un coup. */
public final class Replace {
	/** De 10 à 160 ms, un tiers de seconde en tout : un fichier en lecture seule ne doit pas faire attendre. */
	private static final int WAITS = 5;

	private Replace() {
	}

	/** Sous Windows, un antivirus tient souvent un fichier quelques instants après son écriture : on réessaie. */
	public static void move(Path finished, Path wanted) throws IOException {
		for (int attempt = 0;; attempt++) {
			try {
				once(finished, wanted);
				return;
			} catch (AccessDeniedException e) {
				if (attempt == WAITS) throw e;
				try {
					Thread.sleep(10L << attempt);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					throw new InterruptedIOException();
				}
			}
		}
	}

	private static void once(Path finished, Path wanted) throws IOException {
		try {
			Files.move(finished, wanted, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(finished, wanted, StandardCopyOption.REPLACE_EXISTING);
		}
	}
}
