package portcraft.mods;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import portcraft.core.Invite;
import portcraft.core.Replace;

/**
 * L'invitation gardée pendant que l'ami ferme son jeu et le relance avec d'autres mods. Elle ouvre le monde de l'hôte : elle reste
 * sur ce PC, dans un fichier à part, deux heures au plus, et ne passe jamais par le journal.
 */
public final class Rejoin {
	private static final Duration LIFE = Duration.ofHours(2);
	private static final String FILE = "rejoindre.txt";
	/** Trois lignes courtes : un fichier plus gros n'est pas le nôtre. */
	private static final int MAX_SIZE = 4 * 1024;

	private final Invite invite;
	private final String friend;
	private final Instant kept;

	private Rejoin(Invite invite, String friend, Instant kept) {
		this.invite = invite;
		this.friend = friend;
		this.kept = kept;
	}

	/**
	 * Remplace celle qui était gardée.
	 *
	 * @param work dossier de Portcraft pour les mods d'un ami
	 * @param friend le nom à montrer, ou une chaîne vide
	 */
	public static void keep(Path work, Invite invite, String friend) throws IOException {
		keep(work, invite, friend, Instant.now());
	}

	static void keep(Path work, Invite invite, String friend, Instant now) throws IOException {
		Files.createDirectories(work);
		// createTempFile réserve la lecture au propriétaire sur macOS et Linux.
		Path partial = Files.createTempFile(work, "rejoindre-", ".part");
		try {
			Files.writeString(partial, now.toEpochMilli() + "\n" + invite.encode() + "\n" + friend.replaceAll("\\p{C}", "") + "\n");
			Replace.move(partial, work.resolve(FILE));
		} finally {
			Files.deleteIfExists(partial);
		}
	}

	/** Celle qui est gardée, ou {@code null}. Trop vieille ou illisible, elle est effacée. */
	public static Rejoin read(Path work) {
		return read(work, Instant.now());
	}

	static Rejoin read(Path work, Instant now) {
		Path file = work.resolve(FILE);
		if (!Files.exists(file)) return null;
		try {
			if (Files.size(file) <= MAX_SIZE) {
				List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
				Rejoin rejoin = new Rejoin(Invite.decode(lines.get(1)), lines.get(2), Instant.ofEpochMilli(Long.parseLong(lines.get(0))));
				if (!rejoin.expired(now)) return rejoin;
			}
		} catch (IOException | RuntimeException e) {
			// Écrite par une autre version de Portcraft, ou abîmée : l'ami recollera le lien.
		}
		delete(file);
		return null;
	}

	public Invite invite() {
		return invite;
	}

	public String friend() {
		return friend;
	}

	public boolean expired() {
		return expired(Instant.now());
	}

	/** Dans les deux sens : une horloge reculée ne doit pas la garder sans fin. */
	private boolean expired(Instant now) {
		return Duration.between(kept, now).abs().compareTo(LIFE) > 0;
	}

	/** Elle a servi, ou ne servira plus. */
	public static void forget(Path work) {
		delete(work.resolve(FILE));
	}

	private static void delete(Path file) {
		try {
			Files.deleteIfExists(file);
		} catch (IOException e) {
			// Elle cessera de valoir toute seule, et au plus tard quand l'hôte arrêtera son partage.
		}
	}
}
