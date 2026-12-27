package portcraft.mods;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import portcraft.mods.Finding.Kind;

/**
 * Compare le jeu de l'hôte à celui de l'ami, et ne garde que ce qui empêcherait de jouer ensemble. Les chargeurs vérifient peu de choses :
 * un ami à qui il manque des blocs entre souvent, puis il est éjecté dès qu'il en voit un.
 */
public final class ModCheck {
	/** Ce que change le chargeur de mods, quand l'hôte et l'ami n'ont pas le même. */
	public enum Crossing {
		/** Même chargeur, ou un hôte sans mods : il n'y a rien à en dire. */
		SAME,
		/** Chargeurs différents, mais l'ami peut entrer. */
		OPEN,
		/** Chargeurs différents. L'ami peut entrer s'il désactive ses mods en trop ({@link Kind#EXTRA}). */
		TURN_OFF,
		/** Chargeurs différents, et le jeu de l'hôte a des mods à avoir aussi : il faut à l'ami une installation à part. */
		SEPARATE,
		/** Chargeurs différents, et l'hôte n'a pas pu tout dire de son jeu : l'ami peut essayer. */
		UNSURE
	}

	private static final String NEOFORGE = "neoforge";
	private static final String FORGE = "forge";
	private static final String FABRIC_API = "fabric-api";
	/** Ce que ces chargeurs ajoutent d'eux-mêmes : ils s'en passent avec un ami qui ne l'a pas. */
	private static final Map<String, Set<String>> OWN = Map.of(NEOFORGE, Set.of("neoforge", "c"), FORGE, Set.of("forge", "c"));

	private final ModSheet host;
	private final LocalMods mine;
	private final Map<String, Finding> found = new LinkedHashMap<>();
	/** Un mod du jeu lui-même a changé : personne à nommer. */
	private Finding game;

	private ModCheck(ModSheet host, LocalMods mine) {
		this.host = host;
		this.mine = mine;
	}

	/**
	 * Ce qui bloque d'abord, puis ce qui n'est que conseillé. Vide si l'ami peut entrer tel quel, ou si l'hôte n'a rien pu dire.
	 *
	 * <p>Si l'hôte a un autre chargeur et des mods à avoir aussi, ils sont tous {@link Kind#MISSING}, même ceux que l'ami a déjà : les
	 * siens ne sont pas faits pour ce chargeur. Voir {@link #crossing}.
	 */
	public static List<Finding> compare(ModSheet host, LocalMods mine) {
		if (!host.known()) return List.of();
		ModCheck check = new ModCheck(host, mine);
		if (host.loader().equals(mine.loader())) {
			check.sameLoader();
		} else {
			check.required();
			// Une installation à part règle aussi ce que ses mods à lui exigent.
			boolean apart = !check.found.isEmpty();
			if (!apart) check.demanded();
			check.advised(apart);
		}
		check.blocks();
		List<Finding> all = new ArrayList<>(check.found.values());
		if (check.game != null) all.add(check.game);
		all.sort(Comparator.comparing(Finding::blocking).reversed().thenComparing(Finding::kind)
				.thenComparing(Finding::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Finding::id));
		return all.stream().limit(Bounds.MODS).toList();
	}

	/** Ce que l'on peut dire à l'ami du chargeur de l'hôte. */
	public static Crossing crossing(ModSheet host, LocalMods mine) {
		if (!host.known() || host.loader().isEmpty() || host.loader().equals(mine.loader())) return Crossing.SAME;
		List<Finding> blocking = compare(host, mine).stream().filter(Finding::blocking).toList();
		if (blocking.stream().anyMatch(finding -> finding.kind() != Kind.EXTRA)) return Crossing.SEPARATE;
		if (!host.content().complete()) return Crossing.UNSURE;
		return blocking.isEmpty() ? Crossing.OPEN : Crossing.TURN_OFF;
	}

	// ---- Même chargeur ----

	private void sameLoader() {
		host.content().registries().forEach((registry, byNamespace) -> {
			// Un registre inventé par un mod, que celui-ci permet de ne pas avoir.
			if (host.content().optional().contains(registry) && !mine.content().registries().containsKey(registry)) return;
			byNamespace.forEach((namespace, names) -> {
				// D'une version du jeu à l'autre, son contenu change sans qu'un mod y soit pour rien.
				if (GameContent.ofGame(namespace) && !host.gameVersion().equals(mine.gameVersion())) return;
				if (missing(names, mine.content().names(registry, namespace), host.owner(namespace))) lacks(namespace);
			});
		});
		boolean canReceive = mine.loaded(FABRIC_API) != null || mine.loaded("fabric-registry-sync-v0") != null;
		// Sans elle, l'ami entre avec d'autres numéros pour les mêmes blocs, ou n'entre pas.
		if (host.content().adds() && host.mod(FABRIC_API) != null && !canReceive) lacks(FABRIC_API);
		if (host.loader().equals(NEOFORGE) && mine.content().complete()) neoforge();
		if (host.loader().equals(FORGE) && mine.content().complete()) forge();
		advised(false);
	}

	/** @param owner le mod de l'hôte qui apporte ces noms */
	private boolean missing(Names wanted, Names had, String owner) {
		if (wanted.listed()) return !had.list().containsAll(wanted.list());
		if (had.count() < wanted.count()) return true;
		if (wanted.hash().equals(had.summary().hash())) return false;
		if (had.count() == wanted.count() && !wanted.hash().isEmpty()) return true;
		// L'ami en a davantage : on ne sait pas s'il a aussi tous ceux de l'hôte. Avec la même version du mod, c'est très probable.
		SheetMod theirs = host.mod(owner);
		LocalMod ours = mine.loaded(owner);
		return theirs != null && ours != null && !theirs.version().equals(ours.version());
	}

	/** Ce que Forge vérifie avant de laisser entrer. Un registre à datapacks que l'ami a en trop ne gêne personne. */
	private void forge() {
		channels();
		for (String registry : host.content().dataMaps()) if (!mine.content().dataMaps().contains(registry)) lacks(GameContent.namespace(registry));
	}

	private void channels() {
		GameContent theirs = host.content();
		GameContent ours = mine.content();
		Map<String, Channel> friend = new HashMap<>();
		for (Channel channel : ours.channels()) friend.put(channel.phase() + " " + channel.id(), channel);
		for (Channel channel : theirs.channels()) {
			Channel same = friend.remove(channel.phase() + " " + channel.id());
			if (same == null ? !channel.optional() : differs(channel, same)) lacks(channel.namespace());
		}
		// L'hôte n'a pas ce qui reste. Si sa fiche est incomplète, on n'en sait rien.
		if (theirs.complete()) for (Channel channel : friend.values()) if (!channel.optional()) excess(channel.namespace());
	}

	/** Avec Forge, un mod peut s'entendre avec d'autres versions de lui-même : un « + » suit alors son numéro. */
	private boolean differs(Channel theirs, Channel ours) {
		String wanted = theirs.version();
		String had = ours.version();
		if (host.loader().equals(FORGE)) return !(wanted.endsWith("+") && had.endsWith("+")) && !wanted.replace("+", "").equals(had.replace("+", ""));
		return !wanted.equals(had) || !theirs.flow().equals(ours.flow());
	}

	/** Ce que NeoForge vérifie avant de laisser entrer. */
	private void neoforge() {
		channels();
		GameContent theirs = host.content();
		GameContent ours = mine.content();
		Map<String, Extension> extended = new HashMap<>();
		for (Extension extension : ours.enums()) extended.put(extension.type(), extension);
		for (Extension extension : theirs.enums()) {
			Extension same = extended.remove(extension.type());
			List<String> have = same == null ? List.of() : same.values();
			List<String> absent = extension.values().stream().filter(value -> !have.contains(value)).toList();
			List<String> added = have.stream().filter(value -> !extension.values().contains(value)).toList();
			absent.forEach(this::lacks);
			if (theirs.complete()) added.forEach(this::excess);
			// Les mêmes valeurs dans un autre ordre : le jeu refuse aussi.
			if (absent.isEmpty() && added.isEmpty() && !have.equals(extension.values())) lacks(extension.values().getFirst());
		}
		if (theirs.complete()) for (Extension extension : extended.values()) extension.values().forEach(this::excess);

		both(theirs.flags(), ours.flags());
		both(theirs.dataMaps(), ours.dataMaps());
	}

	private void both(Set<String> theirs, Set<String> ours) {
		for (String mark : theirs) if (!ours.contains(mark)) lacks(GameContent.namespace(mark));
		if (host.content().complete()) for (String mark : ours) if (!theirs.contains(mark)) excess(GameContent.namespace(mark));
	}

	// ---- Chargeurs différents ----

	/** Les mods de l'hôte sans lesquels un ami d'un autre chargeur n'entre pas, ou est éjecté peu après. */
	private void required() {
		Set<String> own = OWN.getOrDefault(host.loader(), Set.of());
		Set<String> names = new HashSet<>();
		host.content().registries().forEach((registry, byNamespace) -> {
			if (host.content().optional().contains(registry) || own.contains(GameContent.namespace(registry))) return;
			names.addAll(byNamespace.keySet());
		});
		names.removeIf(GameContent::ofGame);
		names.addAll(host.content().demands());
		for (Extension extension : host.content().enums()) if (!extension.flow().equals("serverbound")) names.addAll(extension.values());
		names.removeAll(own);
		for (String name : names) need(host.owner(name), true);
		if (host.content().adds() && host.mod(FABRIC_API) != null) need(FABRIC_API, true);
	}

	/** NeoForge coupe lui-même la connexion quand un mod de l'ami exige d'être aussi chez l'hôte. */
	private void demanded() {
		if (!mine.loader().equals(NEOFORGE) || !host.content().complete()) return;
		for (Channel channel : mine.content().channels()) if (!channel.optional()) excess(channel.namespace());
		for (Extension extension : mine.content().enums()) if (!extension.flow().equals("clientbound")) extension.values().forEach(this::excess);
		for (String flag : mine.content().flags()) excess(GameContent.namespace(flag));
	}

	// ---- Résultats ----

	/** Il manque à l'ami quelque chose de l'hôte. */
	private void lacks(String name) {
		if (GameContent.ofGame(name)) {
			game = new Finding(Kind.BLOCK_STATES, true, null, null);
			return;
		}
		String id = host.owner(name);
		if (Bounds.loader(id)) loader();
		else need(id, false);
	}

	/**
	 * Ajoute ce mod de l'hôte, puis ceux dont il a besoin et que l'ami n'a pas.
	 *
	 * @param apart vrai pour une installation à part : ce que l'ami a déjà ne compte pas
	 */
	private void need(String wanted, boolean apart) {
		Deque<String> left = new ArrayDeque<>(List.of(wanted));
		while (!left.isEmpty()) {
			String id = left.remove();
			if (Bounds.ignored(id) || Bounds.loader(id) || found.containsKey(id) && found.get(id).blocking()) continue;
			SheetMod theirs = host.mod(id);
			// L'hôte n'a pas trouvé d'où vient ce contenu : on montre au moins son nom.
			if (theirs == null) theirs = new SheetMod(id, id, "", "", 0, "", List.of(), null, false);
			Finding finding = apart ? new Finding(Kind.MISSING, true, theirs, null) : difference(theirs);
			found.put(id, finding);
			if (finding.kind() == Kind.SETTINGS) continue;
			for (String need : theirs.needs()) if (host.mod(need) != null && (apart || mine.loaded(need) == null)) left.add(need);
		}
	}

	private Finding difference(SheetMod theirs) {
		LocalMod ours = mine.loaded(theirs.id());
		if (ours != null) return new Finding(ours.version().equals(theirs.version()) ? Kind.SETTINGS : Kind.OTHER_VERSION, true, theirs, ours);
		ours = mine.aside(theirs.id(), theirs.version());
		if (ours == null) return new Finding(Kind.MISSING, true, theirs, null);
		return new Finding(ours.version().equals(theirs.version()) ? Kind.DISABLED : Kind.OTHER_VERSION, true, theirs, ours);
	}

	/** Un mod de l'ami exige quelque chose que l'hôte n'a pas. */
	private void excess(String name) {
		LocalMod ours = mine.loaded(mine.owners().getOrDefault(name, name));
		if (ours == null || Bounds.ignored(ours.id())) return;
		if (Bounds.loader(ours.id())) loader();
		// L'hôte l'a aussi : c'est sa version qui diffère, ou un réglage.
		else if (host.loader().equals(mine.loader()) && host.mod(ours.id()) != null) need(ours.id(), false);
		else found.putIfAbsent(ours.id(), new Finding(Kind.EXTRA, true, null, ours));
	}

	/** Même chargeur, mais trop différent : à mettre à jour depuis le lanceur. */
	private void loader() {
		if (!host.loader().equals(mine.loader()) || host.loaderVersion().isEmpty() || host.loaderVersion().equals(mine.loaderVersion())) return;
		String id = host.loader();
		String name = id.equals(FORGE) ? "Forge" : "NeoForge";
		found.putIfAbsent(id, new Finding(Kind.OTHER_VERSION, true, new SheetMod(id, name, host.loaderVersion(), "", 0, "", List.of(), null, false),
				new LocalMod(id, name, mine.loaderVersion(), null, true)));
	}

	/** Les mods qui servent mieux à deux, avec ce dont ils ont besoin. */
	private void advised(boolean apart) {
		for (SheetMod mod : host.mods()) {
			if (!mod.advised() || found.containsKey(mod.id()) || Bounds.ignored(mod.id()) || Bounds.loader(mod.id())) continue;
			if (apart) found.put(mod.id(), new Finding(Kind.ADVISED, false, mod, null));
			else if (mine.loaded(mod.id()) == null) found.put(mod.id(), new Finding(Kind.ADVISED, false, mod, mine.aside(mod.id(), mod.version())));
		}
	}

	/** Un mod qui change les blocs du jeu décale les numéros de tous les suivants. */
	private void blocks() {
		Names theirs = host.content().blocks();
		Names ours = mine.content().blocks();
		if (game != null || theirs == null || ours == null || !host.gameVersion().equals(mine.gameVersion())) return;
		if (!theirs.summary().equals(ours.summary())) game = new Finding(Kind.BLOCK_STATES, false, null, null);
	}
}
