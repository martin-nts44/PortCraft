package portcraft.server;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * La mémoire de ce PC, en mégaoctets.
 *
 * @param total celle installée
 * @param free celle que rien n'utilise pour l'instant
 */
public record Memory(int total, int free) {
	public static final int STEP = 512;
	/** En dessous, un serveur ne démarre pas ou s'arrête vite. */
	public static final int LEAST = 1024;
	/** Java prend plus que son maximum annoncé : son propre fonctionnement s'y ajoute. */
	private static final int OVERHEAD = 512;
	/** À laisser au reste du PC, sinon tout ralentit, jeu compris. */
	private static final int RESERVE = 1024;

	public enum Advice {
		FINE,
		/** Trop peu pour ce type de serveur. */
		LOW,
		/** Tient, mais presque tout le PC y passe. */
		TIGHT,
		/** Dépasse ce qui est libre : le PC va ralentir fortement ou le serveur sera arrêté. */
		TOO_MUCH
	}

	/** Zéro partout si la réponse n'est pas fiable : aucun conseil n'est alors donné. */
	public static Memory now() {
		if (!(ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean system)) return new Memory(0, 0);
		String name = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		// macOS garde presque toute la mémoire pour lui et la rend à la demande : le chiffre de Java ferait peur pour rien.
		if (name.startsWith("mac")) return new Memory(0, 0);
		long free = name.startsWith("linux") ? available(system.getFreeMemorySize()) : system.getFreeMemorySize();
		return new Memory(megabytes(system.getTotalMemorySize()), megabytes(free));
	}

	/** Linux compte à part ce qu'il peut libérer aussitôt, que Java dit occupé. */
	private static long available(long fallback) {
		try (Stream<String> lines = Files.lines(Path.of("/proc/meminfo"))) {
			return lines.filter(line -> line.startsWith("MemAvailable:")).findFirst()
					.map(line -> Long.parseLong(line.replaceAll("\\D", "")) * 1024).orElse(fallback);
		} catch (IOException | RuntimeException e) {
			return fallback;
		}
	}

	/** Ce qu'un serveur prend vraiment, au plus fort. */
	public static int realUse(int memoryMb) {
		return memoryMb + OVERHEAD;
	}

	/** Le minimum confortable pour quelques amis. */
	public static int comfortable(ServerKind kind) {
		return switch (kind) {
			case VANILLA -> 1536;
			case PLUGINS -> 2048;
			case MODS -> 3072;
			case HYBRID -> 4096;
		};
	}

	/** Le réglage de départ : confortable si le PC le permet, sinon ce qu'il peut offrir. */
	public int suggested(ServerKind kind) {
		int wanted = comfortable(kind);
		if (total == 0) return wanted;
		int most = Math.max(LEAST, (total / 2) / STEP * STEP);
		return Math.min(wanted, most);
	}

	/** La limite du réglage : au-delà, le jeu lui-même n'aurait plus de place. */
	public int most() {
		return total == 0 ? 16_384 : Math.max(LEAST, (total - 2 * RESERVE) / STEP * STEP);
	}

	public Advice advice(ServerKind kind, int memoryMb) {
		if (total > 0 && realUse(memoryMb) > free) return Advice.TOO_MUCH;
		if (total > 0 && realUse(memoryMb) + RESERVE > free) return Advice.TIGHT;
		return memoryMb < comfortable(kind) ? Advice.LOW : Advice.FINE;
	}

	private static int megabytes(long bytes) {
		return (int) Math.min(Integer.MAX_VALUE, bytes / (1024 * 1024));
	}
}
