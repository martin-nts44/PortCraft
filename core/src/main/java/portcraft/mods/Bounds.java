package portcraft.mods;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import portcraft.server.OtherVersions;

/** Ce qu'une fiche a le droit de contenir. L'hôte l'écrit, l'ami la lit : le premier n'envoie rien que le second refuserait. */
final class Bounds {
	static final int MODS = 1000;
	static final int GROUPS = 4000;
	static final int NAMES = 200_000;
	static final int NEEDS = 100;
	static final int PROTOCOLS = 64;
	static final int CHANNELS = 10_000;
	static final int ENUMS = 200;
	static final int VALUES = 10_000;
	static final int MARKS = 2000;
	static final int NAME = 80;
	static final int VERSION = 40;
	static final long MAX_FILE = 200L * 1024 * 1024;

	static final Pattern MOD = Pattern.compile("[A-Za-z0-9_.-]{1,64}");
	static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]{1,64}");
	static final Pattern PATH = Pattern.compile("[a-z0-9_./-]{1,128}");
	static final Pattern ID = Pattern.compile("[a-z0-9_.-]{1,64}:[a-z0-9_./-]{1,128}");
	/** Une table de données, puis le registre qu'elle complète. */
	static final Pattern PAIR = Pattern.compile(ID.pattern() + " " + ID.pattern());
	/** Un espace de noms, ou une valeur d'énumération. */
	static final Pattern OWNED = Pattern.compile("[A-Za-z0-9_.$-]{1,128}");
	static final Pattern CLASS = Pattern.compile("[A-Za-z0-9_.$]{1,200}");
	static final Pattern PLAYER = Pattern.compile("[A-Za-z0-9_]{1,16}");
	static final Pattern GAME = Pattern.compile("[0-9A-Za-z._-]{1,40}");
	static final Pattern LOADER = Pattern.compile("[a-z]{0,16}");
	static final Pattern PHASE = Pattern.compile("configuration|play");
	static final Pattern FLOW = Pattern.compile("|clientbound|serverbound");
	static final Pattern HASH = Pattern.compile("[0-9a-f]{0,64}");
	static final Pattern SHA512 = Pattern.compile("[0-9a-f]{128}");
	static final Pattern SLUG = Pattern.compile("[a-z0-9_-]{0,100}");

	private static final Pattern UNSAFE = Pattern.compile("[/\\\\:*?\"<>|\\p{C}]");
	/** Le jeu, Java et les chargeurs, que les chargeurs comptent parmi les mods. */
	private static final Set<String> LOADERS = Set.of("minecraft", "java", "fabricloader", "quilt_loader", "neoforge", "forge", "fml");

	private Bounds() {
	}

	/** Un nom de fichier à montrer. Il ne sert jamais à écrire. */
	static boolean file(String name) {
		return name.length() > 4 && name.length() <= 150 && name.toLowerCase(Locale.ROOT).endsWith(".jar") && !name.contains("..") && !UNSAFE.matcher(name).find();
	}

	/** Un texte venu d'ailleurs, sans couleur, retour à la ligne ni caractère invisible qui tromperait l'affichage. */
	static String clean(String text, int most) {
		String clean = text.replaceAll("\\s+", " ").replaceAll("§[0-9A-FK-ORa-fk-orXx]?|\\p{C}", "").strip();
		if (clean.codePointCount(0, clean.length()) <= most) return clean;
		return clean.substring(0, clean.offsetByCodePoints(0, most - 1)).stripTrailing() + "…";
	}

	static boolean loader(String id) {
		return LOADERS.contains(id);
	}

	/** Portcraft est forcément des deux côtés. */
	static boolean portcraft(String id) {
		return id.equals("portcraft") || id.startsWith("portcraft-") || id.startsWith("portcraft_");
	}

	/** Ce qu'il ne faut jamais réclamer à un ami, ni lui faire changer. */
	static boolean ignored(String id) {
		return portcraft(id) || OtherVersions.hostOnly(id);
	}
}
