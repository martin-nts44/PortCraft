package portcraft.mods;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Set;
import java.util.TreeSet;

/**
 * Des noms de contenu, par ordre alphabétique, ou seulement leur nombre et leur empreinte quand la liste serait trop longue à envoyer.
 *
 * @param list vide s'il n'y a que le nombre et l'empreinte
 * @param hash {@code null} si la liste est là, et vide si l'on sait seulement qu'il y en a au moins {@code count}
 */
public record Names(Set<String> list, int count, String hash) {
	/** On sait que le mod ajoute du contenu, sans savoir quoi. */
	static final Names SOME = new Names(Set.of(), 1, "");
	static final Names NONE = new Names(Set.of(), 0, null);
	private static final int HASH_BYTES = 16;

	public static Names of(Collection<String> names) {
		Set<String> sorted = Collections.unmodifiableSet(new TreeSet<>(names));
		return new Names(sorted, sorted.size(), null);
	}

	/** Des lignes dont on ne garde que l'empreinte. L'ordre compte. */
	public static Names digest(int count, Collection<String> lines) {
		return new Names(Set.of(), count, hash(lines));
	}

	public boolean listed() {
		return hash == null;
	}

	Names summary() {
		return listed() ? digest(count, list) : this;
	}

	private static String hash(Collection<String> lines) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			for (String line : lines) digest.update((line + "\n").getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest.digest(), 0, HASH_BYTES);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
