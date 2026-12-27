package portcraft.server;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Les conditions de version que les mods posent les uns aux autres, lues comme le fait chaque chargeur. Dans le doute, la réponse est
 * {@link Match#UNKNOWN} : Portcraft ne refuse que ce qui empêcherait le jeu de démarrer à coup sûr.
 */
final class Ranges {
	enum Match {
		YES, NO, UNKNOWN;

		Match and(Match other) {
			return this == NO || other == NO ? NO : this == YES ? other : UNKNOWN;
		}

		Match or(Match other) {
			return this == YES || other == YES ? YES : this == NO ? other : UNKNOWN;
		}

		static Match of(boolean yes) {
			return yes ? YES : NO;
		}
	}

	private static final Pattern FABRIC = Pattern.compile("(\\d{1,9}(?:\\.\\d{1,9})*)(?:-([-0-9A-Za-z.]*))?(?:\\+.*)?");
	private static final Pattern WILDCARD = Pattern.compile("(\\d{1,9}(?:\\.\\d{1,9})*)(?:\\.[xX*])+(?:\\+.*)?");
	private static final Pattern MAVEN_SET = Pattern.compile("([\\[(])([^\\[\\]()]*)([\\])])");
	private static final Pattern MAVEN_PART = Pattern.compile("([^0-9a-z]*)(\\d+|[a-z]+)");
	/** L'ordre de Maven. Une version finie vient après « snapshot » ; un mot inconnu, après tous les autres. */
	private static final List<String> QUALIFIERS = List.of("alpha", "beta", "milestone", "rc", "snapshot", "", "sp");

	private record Semantic(int[] numbers, String trial) {
		int number(int index) {
			return index < numbers.length ? numbers[index] : 0;
		}
	}

	private Ranges() {
	}

	/** Une condition de Fabric, comme « &gt;=1.2 &lt;2 », « ~1.21.1 » ou « 1.x ». */
	static Match fabric(String condition, String version) {
		Match all = Match.YES;
		for (String part : condition.strip().split("\\s+")) if (!part.isEmpty() && !part.equals("*")) all = all.and(single(part, version));
		return all;
	}

	private static Match single(String part, String version) {
		String sign = "=";
		String wanted = part;
		for (String each : List.of(">=", "<=", ">", "<", "=", "~", "^")) {
			if (!part.startsWith(each)) continue;
			sign = each;
			wanted = part.substring(each.length());
			break;
		}
		Semantic here = semantic(version);
		if (here == null) return !version.isEmpty() && version.equals(wanted) ? Match.YES : Match.UNKNOWN;
		Matcher wildcard = WILDCARD.matcher(wanted);
		if (wildcard.matches()) {
			int[] fixed = numbers(wildcard.group(1));
			if (!sign.equals("=")) return Match.UNKNOWN;
			for (int i = 0; i < fixed.length; i++) if (here.number(i) != fixed[i]) return Match.NO;
			return Match.YES;
		}
		Semantic limit = semantic(wanted);
		if (limit == null) return Match.UNKNOWN;
		int order = compare(here, limit);
		return Match.of(switch (sign) {
			case ">=" -> order >= 0;
			case "<=" -> order <= 0;
			case ">" -> order > 0;
			case "<" -> order < 0;
			case "~" -> order >= 0 && here.number(0) == limit.number(0) && here.number(1) == limit.number(1);
			case "^" -> order >= 0 && here.number(0) == limit.number(0);
			default -> order == 0;
		});
	}

	private static Semantic semantic(String version) {
		Matcher matcher = FABRIC.matcher(version);
		return matcher.matches() ? new Semantic(numbers(matcher.group(1)), matcher.group(2)) : null;
	}

	private static int[] numbers(String text) {
		return Arrays.stream(text.split("\\.")).mapToInt(Integer::parseInt).toArray();
	}

	private static int compare(Semantic a, Semantic b) {
		for (int i = 0; i < Math.max(a.numbers.length, b.numbers.length); i++) {
			int order = Integer.compare(a.number(i), b.number(i));
			if (order != 0) return order;
		}
		// « 1.0-beta » vient avant « 1.0 ».
		if (a.trial == null || b.trial == null) return Boolean.compare(a.trial == null, b.trial == null);
		String[] left = a.trial.isEmpty() ? new String[0] : a.trial.split("\\.");
		String[] right = b.trial.isEmpty() ? new String[0] : b.trial.split("\\.");
		for (int i = 0; i < Math.min(left.length, right.length); i++) {
			boolean number = left[i].matches("\\d+");
			if (number != right[i].matches("\\d+")) return number ? -1 : 1;
			int order = number && left[i].length() != right[i].length() ? Integer.compare(left[i].length(), right[i].length()) : left[i].compareTo(right[i]);
			if (order != 0) return order;
		}
		return Integer.compare(left.length, right.length);
	}

	/** Une condition de NeoForge, comme « [1.2,2) » ou « [1.21,1.22),[26.1,) ». Un numéro seul n'est qu'un conseil. */
	static Match maven(String condition, String version) {
		String text = condition.strip();
		if (text.isEmpty() || text.equals("*") || !text.startsWith("[") && !text.startsWith("(")) return Match.YES;
		Match any = Match.NO;
		Matcher sets = MAVEN_SET.matcher(text);
		int end = 0;
		while (sets.find()) {
			if (!text.substring(end, sets.start()).replace(",", "").isBlank()) return Match.UNKNOWN;
			end = sets.end();
			String[] limits = sets.group(2).split(",", -1);
			if (limits.length > 2) return Match.UNKNOWN;
			String least = limits[0].strip();
			String most = limits[limits.length - 1].strip();
			if (least.isEmpty() && most.isEmpty()) return Match.YES;
			if (version.isEmpty()) return Match.UNKNOWN;
			int low = least.isEmpty() ? 1 : compareMaven(version, least);
			int high = most.isEmpty() ? -1 : compareMaven(version, most);
			any = any.or(Match.of((low > 0 || low == 0 && sets.group(1).equals("[")) && (high < 0 || high == 0 && sets.group(3).equals("]"))));
		}
		return end == text.length() ? any : Match.UNKNOWN;
	}

	/** Le même ordre que Maven : « 1.21.1 » vient après « 1.21-3 », car ce qui suit un tiret compte moins que ce qui suit un point. */
	static int compareMaven(String a, String b) {
		return compareLists(parts(a), parts(b));
	}

	/** Des nombres, des mots, et une liste pour ce qui suit un tiret ou un passage des chiffres aux lettres. */
	private static List<Object> parts(String version) {
		List<Object> all = new ArrayList<>();
		List<List<Object>> open = new ArrayList<>(List.of(all));
		Matcher matcher = MAVEN_PART.matcher(JarInfo.lower(version));
		boolean first = true;
		boolean wasNumber = false;
		while (matcher.find()) {
			String text = matcher.group(2);
			boolean number = Character.isDigit(text.charAt(0));
			boolean dash = matcher.group(1).endsWith("-") || matcher.group(1).isEmpty() && number != wasNumber;
			if (!first && dash) {
				List<Object> deeper = new ArrayList<>();
				open.getLast().add(deeper);
				open.add(deeper);
			}
			// « b2 » veut dire « beta 2 », mais « 3.1.0c » garde son « c ».
			boolean numbered = matcher.end() < version.length() && Character.isDigit(version.charAt(matcher.end()));
			open.getLast().add(number ? new BigInteger(text) : word(text, numbered));
			first = false;
			wasNumber = number;
		}
		// « 1.0.0 » vaut « 1 ».
		for (List<Object> list : open.reversed()) {
			for (int i = list.size() - 1; i >= 0; i--) {
				if (compareToNothing(list.get(i)) == 0) list.remove(i);
				else if (!(list.get(i) instanceof List)) break;
			}
		}
		return all;
	}

	private static String word(String text, boolean numbered) {
		return switch (text) {
			case "a" -> numbered ? "alpha" : text;
			case "b" -> numbered ? "beta" : text;
			case "m" -> numbered ? "milestone" : text;
			case "cr" -> "rc";
			case "ga", "final", "release" -> "";
			default -> text;
		};
	}

	private static int compareLists(List<?> a, List<?> b) {
		for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
			int order = i >= a.size() ? -compareToNothing(b.get(i)) : i >= b.size() ? compareToNothing(a.get(i)) : comparePart(a.get(i), b.get(i));
			if (order != 0) return order;
		}
		return 0;
	}

	private static int comparePart(Object one, Object two) {
		if (one instanceof BigInteger first && two instanceof BigInteger second) return first.compareTo(second);
		if (one instanceof List<?> first && two instanceof List<?> second) return compareLists(first, second);
		if (one instanceof String first && two instanceof String second) {
			int order = Integer.compare(rank(first), rank(second));
			return order != 0 || rank(first) < QUALIFIERS.size() ? order : first.compareTo(second);
		}
		return Integer.compare(weight(one), weight(two));
	}

	/** « 1.1 », puis « 1-1 », puis « 1-mot ». */
	private static int weight(Object part) {
		return part instanceof BigInteger ? 2 : part instanceof List ? 1 : 0;
	}

	/** Devant rien, un zéro ne compte pas, et « beta » vient avant. */
	private static int compareToNothing(Object part) {
		if (part instanceof BigInteger number) return number.signum();
		if (part instanceof String word) return Integer.compare(rank(word), rank(""));
		for (Object each : (List<?>) part) if (compareToNothing(each) != 0) return compareToNothing(each);
		return 0;
	}

	private static int rank(String word) {
		int index = QUALIFIERS.indexOf(word);
		return index < 0 ? QUALIFIERS.size() : index;
	}
}
