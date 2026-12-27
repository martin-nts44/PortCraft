package portcraft.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import portcraft.mods.Finding.Kind;
import portcraft.mods.ModCheck.Crossing;

class ModCheckTest {
	private static final String BLOCK = "minecraft:block";
	private static final Names VANILLA = Names.of(Set.of("stone", "dirt"));

	/** Un des deux jeux, à remplir. */
	private static final class Side {
		final String loader;
		String loaderVersion = "1";
		String version = "1.21.1";
		final List<SheetMod> sheet = new ArrayList<>();
		final List<LocalMod> local = new ArrayList<>();
		final Map<String, String> aliases = new HashMap<>();
		final Map<String, String> owners = new HashMap<>();
		final Map<String, Map<String, Names>> registries = new HashMap<>(Map.of(BLOCK, new HashMap<>(Map.of("minecraft", VANILLA))));
		final Set<String> optional = new HashSet<>();
		final List<Channel> channels = new ArrayList<>();
		final List<Extension> enums = new ArrayList<>();
		final Set<String> flags = new HashSet<>();
		final Set<String> dataMaps = new HashSet<>();
		Names blocks = Names.digest(2, List.of("a", "b"));
		boolean complete = true;

		Side(String loader) {
			this.loader = loader;
			local.add(new LocalMod("portcraft", "Portcraft", "1.3.0", Path.of("portcraft.jar"), true));
			if (loader.equals("fabric")) mod("fabric-api", "0.116");
		}

		/** Un mod installé, sans rien de particulier. */
		Side mod(String id, String version, String... needs) {
			sheet.add(new SheetMod(id, id, version, id + ".jar", 1, "", List.of(needs), null, false));
			local.add(new LocalMod(id, id, version, Path.of(id + ".jar"), true));
			return this;
		}

		Side aside(String id, String version) {
			local.add(new LocalMod(id, id, version, Path.of(id + ".jar.disabled"), false));
			return this;
		}

		Side advised(String id, String version) {
			sheet.add(new SheetMod(id, id, version, id + ".jar", 1, "", List.of(), null, true));
			return this;
		}

		Side without(String id) {
			sheet.removeIf(mod -> mod.id().equals(id));
			local.removeIf(mod -> mod.id().equals(id));
			return this;
		}

		Side adds(String registry, String namespace, String... names) {
			registries.computeIfAbsent(registry, key -> new HashMap<>()).put(namespace, Names.of(List.of(names)));
			return this;
		}

		Side channel(String id, String version, String flow, boolean optional) {
			channels.add(new Channel(id, "play", version, flow, optional));
			return this;
		}

		GameContent content() {
			return new GameContent(registries, optional, channels, enums, flags, dataMaps, blocks, complete);
		}

		ModSheet host() {
			return new ModSheet(ModSheet.Kind.WORLD, "Alex", version, 767, List.of(), loader, loaderVersion, sheet, owners, content());
		}

		LocalMods friend() {
			return new LocalMods(version, 767, loader, loaderVersion, local, aliases, owners, content());
		}
	}

	private static Side fabric() {
		return new Side("fabric");
	}

	private static Side neoforge() {
		return new Side("neoforge");
	}

	private static Side forge() {
		return new Side("forge");
	}

	/** Paper : ni mods ni chargeur. */
	private static ModSheet paper() {
		return new ModSheet(ModSheet.Kind.PLUGINS, "Alex", "1.21.1", 767, List.of(), "", "", List.of(), Map.of(), GameContent.PLAIN);
	}

	private static List<String> compare(ModSheet host, LocalMods friend) {
		return ModCheck.compare(host, friend).stream().map(finding -> finding.kind() + " " + finding.id() + (finding.blocking() ? " !" : "")).toList();
	}

	private static List<String> compare(Side host, Side friend) {
		return compare(host.host(), friend.friend());
	}

	private static Side lootr(Side side, String version) {
		return side.mod("lootr", version, "fabric-api").adds(BLOCK, "lootr", "lootr_chest", "lootr_barrel");
	}

	// ---- Même chargeur ----

	@Test
	void findsNothingBetweenEqualGames() {
		assertEquals(List.of(), compare(lootr(fabric(), "1"), lootr(fabric(), "1")));
		assertEquals(List.of(), compare(neoforge(), neoforge()));
	}

	@Test
	void namesAMissingMod() {
		ModSheet host = lootr(fabric(), "1").host();
		assertEquals(List.of("MISSING lootr !"), compare(host, fabric().friend()));
		Finding finding = ModCheck.compare(host, fabric().friend()).getFirst();
		assertEquals(host.mod("lootr"), finding.host());
		assertNull(finding.mine());
	}

	@Test
	void findsAModPutAside() {
		assertEquals(List.of("DISABLED lootr !"), compare(lootr(fabric(), "1"), fabric().aside("lootr", "1")));
		assertEquals(List.of("OTHER_VERSION lootr !"), compare(lootr(fabric(), "2"), fabric().aside("lootr", "1")));
		// La bonne version est là aussi : c'est elle qu'il faut activer.
		Finding finding = ModCheck.compare(lootr(fabric(), "2").host(), fabric().aside("lootr", "1").aside("lootr", "2").friend()).getFirst();
		assertEquals(Kind.DISABLED, finding.kind());
		assertEquals("2", finding.mine().version());
		assertFalse(finding.mine().enabled());
	}

	@Test
	void tellsAnotherVersionFromAnotherSetting() {
		assertEquals(List.of("OTHER_VERSION lootr !"), compare(lootr(fabric(), "2"), fabric().mod("lootr", "1").adds(BLOCK, "lootr", "lootr_chest")));
		assertEquals(List.of("SETTINGS lootr !"), compare(lootr(fabric(), "1"), fabric().mod("lootr", "1").adds(BLOCK, "lootr", "lootr_chest")));
	}

	@Test
	void doesNotMindAnotherVersionWithTheSameContent() {
		assertEquals(List.of(), compare(lootr(fabric(), "2"), lootr(fabric(), "1")));
		assertEquals(List.of(), compare(lootr(fabric(), "2"), lootr(fabric(), "1").adds(BLOCK, "lootr", "lootr_chest", "lootr_barrel", "new_one")));
	}

	/** Sodium, une minimap : chez l'un ou chez l'autre, ils ne changent rien. */
	@Test
	void neverMentionsWhatChangesNothing() {
		assertEquals(List.of(), compare(fabric().mod("sodium", "0.6"), fabric().mod("iris", "1.8")));
		assertEquals(List.of(), compare(fabric(), lootr(fabric(), "1")));
		assertEquals(List.of(), compare(neoforge().mod("sodium", "0.6"), neoforge().mod("lootr", "1").adds(BLOCK, "lootr", "lootr_chest")));
	}

	@Test
	void addsWhatAMissingModNeeds() {
		Side host = fabric().mod("lib", "3").mod("deep", "1").mod("big", "1", "lib", "fabric-api").adds(BLOCK, "big", "a");
		host.sheet.replaceAll(mod -> mod.id().equals("lib") ? new SheetMod("lib", "lib", "3", "", 0, "", List.of("deep", "big", "gone"), null, false) : mod);
		assertEquals(List.of("MISSING big !", "MISSING deep !", "MISSING lib !"), compare(host, fabric()));
		// Une dépendance déjà là, même dans une autre version, sera contrôlée au moment de préparer les mods.
		assertEquals(List.of("MISSING big !"), compare(host, fabric().mod("lib", "2")));
		assertEquals(List.of("DISABLED deep !", "MISSING big !", "OTHER_VERSION lib !"),
				compare(host, fabric().aside("lib", "2").aside("deep", "1")).stream().sorted().toList());
	}

	@Test
	void asksForFabricApiOnlyWhenTheHostSendsContent() {
		assertEquals(List.of("MISSING fabric-api !", "MISSING lootr !"), compare(lootr(fabric(), "1"), fabric().without("fabric-api")));
		assertEquals(List.of("DISABLED fabric-api !"), compare(lootr(fabric(), "1"), lootr(fabric().without("fabric-api"), "1").aside("fabric-api", "0.116")));
		assertEquals(List.of(), compare(fabric(), fabric().without("fabric-api")));
		// Livrée par morceaux dans d'autres mods.
		Side pieces = lootr(fabric().without("fabric-api"), "1").mod("fabric-registry-sync-v0", "5");
		assertEquals(List.of(), compare(lootr(fabric(), "1"), pieces));
		// L'hôte s'en passe : son ami aussi.
		assertEquals(List.of(), compare(lootr(fabric().without("fabric-api"), "1"), lootr(fabric().without("fabric-api"), "1")));
	}

	@Test
	void forgivesOnlyWholeOptionalRegistries() {
		Side host = fabric().mod("lib", "1").adds("lib:things", "lib", "a");
		assertEquals(List.of("MISSING lib !"), compare(host, fabric()));
		host.optional.add("lib:things");
		assertEquals(List.of(), compare(host, fabric()));
		assertEquals(List.of("OTHER_VERSION lib !"), compare(host, fabric().mod("lib", "2").adds("lib:things", "lib", "b")));
	}

	@Test
	void showsContentWithoutAKnownOwner() {
		assertEquals(List.of("MISSING mystery !"), compare(fabric().adds(BLOCK, "mystery", "a"), fabric()));
		Side host = fabric().mod("cloth-config", "15").adds(BLOCK, "cloth-config2", "a");
		host.owners.put("cloth-config2", "cloth-config");
		assertEquals(List.of("MISSING cloth-config !"), compare(host, fabric()));
	}

	@Test
	void knowsAModByItsOtherNames() {
		Side friend = fabric().mod("lootr-fork", "1");
		friend.aliases.put("lootr", "lootr-fork");
		Finding finding = ModCheck.compare(lootr(fabric(), "1").host(), friend.friend()).getFirst();
		assertEquals("lootr-fork", finding.mine().id());
	}

	@Test
	void comparesShortenedGroups() {
		Side host = fabric().mod("big", "2");
		Names all = Names.of(List.of("a", "b"));
		host.registries.get(BLOCK).put("big", all.summary());
		assertEquals(List.of(), compare(host, fabric().mod("big", "1").adds(BLOCK, "big", "a", "b")));
		assertEquals(List.of("MISSING big !"), compare(host, fabric()));
		assertEquals(List.of("OTHER_VERSION big !"), compare(host, fabric().mod("big", "1").adds(BLOCK, "big", "a")));
		assertEquals(List.of("SETTINGS big !"), compare(host, fabric().mod("big", "2").adds(BLOCK, "big", "a", "c")));
		// Plus de noms que l'hôte : sans doute les siens et d'autres, sauf si les versions diffèrent.
		assertEquals(List.of(), compare(host, fabric().mod("big", "2").adds(BLOCK, "big", "a", "b", "c")));
		assertEquals(List.of("OTHER_VERSION big !"), compare(host, fabric().mod("big", "1").adds(BLOCK, "big", "a", "b", "c")));
	}

	@Test
	void noticesAChangedGame() {
		Side host = fabric();
		host.blocks = Names.digest(3, List.of("a", "b", "c"));
		assertEquals(List.of("BLOCK_STATES "), compare(host, fabric()));
		Side other = fabric();
		other.version = "1.21";
		assertEquals(List.of(), compare(host, other));
		other.blocks = null;
		other.version = host.version;
		assertEquals(List.of(), compare(host, other));
		assertEquals(List.of("BLOCK_STATES  !"), compare(fabric().adds(BLOCK, "minecraft", "stone", "dirt", "new_stone"), fabric()));
	}

	@Test
	void onlyAdvisesWhatHelpsBoth() {
		ModSheet host = fabric().advised("carryon", "2").host();
		assertEquals(List.of("ADVISED carryon"), compare(host, fabric().friend()));
		assertEquals(List.of(), compare(host, fabric().mod("carryon", "1").friend()));
		assertFalse(ModCheck.compare(host, fabric().aside("carryon", "2").friend()).getFirst().mine().enabled());
	}

	@Test
	void putsWhatBlocksFirst() {
		Side host = lootr(fabric().advised("abc", "1"), "1").mod("zed", "1").adds(BLOCK, "zed", "a");
		assertEquals(List.of("MISSING lootr !", "MISSING zed !", "ADVISED abc"), compare(host, fabric()));
	}

	/** Une fiche piégée pourrait nommer Portcraft, ou un outil qui ne sert que chez l'hôte. */
	@Test
	void neverTouchesPortcraftNorTheHostsTools() {
		Side host = fabric().mod("viafabric", "1").adds(BLOCK, "viafabric", "a").adds(BLOCK, "portcraft", "b").advised("viaversion", "1").advised("portcraft-mc1-21", "9")
				.adds(BLOCK, "evil", "x");
		host.owners.put("evil", "portcraft");
		assertEquals(List.of(), compare(host, fabric()));
		Side friend = neoforge().channel("portcraft:x", "1", "", false);
		assertEquals(List.of(), compare(neoforge(), friend));
	}

	@Test
	void saysNothingWithoutASheet() {
		assertEquals(List.of(), compare(ModSheet.UNKNOWN, neoforge().channel("create:main", "1", "", false).friend()));
		assertEquals(Crossing.SAME, ModCheck.crossing(ModSheet.UNKNOWN, fabric().friend()));
	}

	@Test
	void staysQuickWithAHostileSheet() {
		Side host = fabric();
		host.sheet.clear();
		IntStream.range(0, 1000).forEach(i -> host.mod("m" + i, "1", "m" + (i + 1) % 1000, "m" + (i + 500) % 1000).adds(BLOCK, "m" + i, "a"));
		IntStream.range(0, 3000).forEach(i -> host.adds("minecraft:item", "n" + i, "a"));
		assertEquals(1000, compare(host, fabric()).size());
	}

	// ---- NeoForge ----

	@Test
	void followsTheRulesOfNeoForgeChannels() {
		Side required = neoforge().mod("create", "6").channel("create:main", "1", "", false);
		assertEquals(List.of("MISSING create !"), compare(required, neoforge()));
		assertEquals(List.of("DISABLED create !"), compare(required, neoforge().aside("create", "6")));
		assertEquals(List.of(), compare(required, required));
		assertEquals(List.of(), compare(neoforge().mod("jade", "1").channel("jade:a", "1", "", true), neoforge()));
		assertEquals(List.of(), compare(neoforge(), neoforge().mod("jade", "1").channel("jade:a", "1", "", true)));
	}

	@Test
	void namesAnExtraMod() {
		Side friend = neoforge().mod("create", "6").channel("create:main", "1", "", false);
		assertEquals(List.of("EXTRA create !"), compare(neoforge(), friend));
		Finding finding = ModCheck.compare(neoforge().host(), friend.friend()).getFirst();
		assertNull(finding.host());
		assertEquals(Path.of("create.jar"), finding.mine().file());
		// L'hôte n'a pas pu lire tous ses canaux : le sien y est peut-être.
		Side unsure = neoforge();
		unsure.complete = false;
		assertEquals(List.of(), compare(unsure, friend));
	}

	@Test
	void comparesChannelVersionsAndDirections() {
		Side host = neoforge().mod("jade", "2").channel("jade:a", "2", "", true);
		assertEquals(List.of("OTHER_VERSION jade !"), compare(host, neoforge().mod("jade", "1").channel("jade:a", "1", "", true)));
		assertEquals(List.of("SETTINGS jade !"), compare(host, neoforge().mod("jade", "2").channel("jade:a", "2", "clientbound", true)));
		// L'ami a un canal de plus, d'un mod que l'hôte a aussi.
		assertEquals(List.of("OTHER_VERSION jade !"), compare(host, neoforge().mod("jade", "3").channel("jade:a", "2", "", true).channel("jade:b", "1", "", false)));
	}

	@Test
	void comparesEnumsFlagsAndDataMaps() {
		Side host = neoforge().mod("create", "6");
		host.enums.add(new Extension("Rarity", "", List.of("CREATE_A", "CREATE_B")));
		host.owners.putAll(Map.of("CREATE_A", "create", "CREATE_B", "create"));
		assertEquals(List.of("MISSING create !"), compare(host, neoforge()));
		assertEquals(List.of("EXTRA create !"), compare(neoforge(), host));
		Side swapped = neoforge().mod("create", "6");
		swapped.enums.add(new Extension("Rarity", "", List.of("CREATE_B", "CREATE_A")));
		assertEquals(List.of("SETTINGS create !"), compare(host, swapped));

		Side flag = neoforge().mod("aether", "1");
		flag.flags.add("aether:sky");
		assertEquals(List.of("MISSING aether !"), compare(flag, neoforge()));
		assertEquals(List.of("EXTRA aether !"), compare(neoforge(), flag));

		Side map = neoforge().mod("aether", "1");
		map.dataMaps.add("aether:fuel minecraft:item");
		assertEquals(List.of("MISSING aether !"), compare(map, neoforge()));
		assertEquals(List.of("EXTRA aether !"), compare(neoforge(), map));
	}

	@Test
	void saysWhenNeoForgeItselfIsTooOld() {
		Side host = neoforge().mod("neoforge", "21.1.255").adds("minecraft:attribute", "neoforge", "a", "b");
		host.loaderVersion = "21.1.255";
		Side friend = neoforge().mod("neoforge", "21.1.90").adds("minecraft:attribute", "neoforge", "a");
		friend.loaderVersion = "21.1.90";
		Finding finding = ModCheck.compare(host.host(), friend.friend()).getFirst();
		assertEquals(Kind.OTHER_VERSION, finding.kind());
		assertEquals("neoforge", finding.id());
		assertEquals("21.1.90", finding.mine().version());
		assertNull(finding.mine().file());
	}

	// ---- Chargeurs différents, et serveurs sans mods ----

	@Test
	void asksNothingForAPluginServer() {
		assertEquals(List.of(), compare(paper(), lootr(fabric(), "1").friend()));
		assertEquals(List.of(), compare(paper(), neoforge().mod("jade", "1").channel("jade:a", "1", "", true).friend()));
		assertEquals(Crossing.SAME, ModCheck.crossing(paper(), fabric().friend()));
		// Mais son propre jeu refuse d'entrer là où ce mod manque.
		assertEquals(List.of("EXTRA create !"), compare(paper(), neoforge().mod("create", "6").channel("create:main", "1", "", false).friend()));
	}

	private static void crossing(Crossing expected, List<String> findings, Side host, Side friend) {
		assertEquals(findings, compare(host, friend));
		assertEquals(expected, ModCheck.crossing(host.host(), friend.friend()));
	}

	@Test
	void letsOtherLoadersInWhenNothingIsRequired() {
		crossing(Crossing.OPEN, List.of(), neoforge().mod("sodium", "1").channel("jade:a", "1", "", true), fabric());
		crossing(Crossing.OPEN, List.of(), fabric().mod("sodium", "1"), neoforge().channel("jade:a", "1", "", true));
		// Ce que NeoForge ajoute seul ne gêne pas, et le contenu de l'ami non plus.
		crossing(Crossing.OPEN, List.of(), neoforge().adds("minecraft:attribute", "neoforge", "a").adds("neoforge:things", "neoforge", "b"), lootr(fabric(), "1"));
		crossing(Crossing.OPEN, List.of("ADVISED carryon"), fabric().advised("carryon", "1"), neoforge());
		crossing(Crossing.OPEN, List.of(), fabric().advised("carryon", "1"), neoforge().mod("carryon", "2"));
	}

	@Test
	void wantsASeparateGameWhenTheHostHasContent() {
		// Même s'il a déjà le mod : le sien n'est pas fait pour ce chargeur.
		crossing(Crossing.SEPARATE, List.of("MISSING lootr !"), lootr(neoforge(), "1"), lootr(fabric(), "1"));
		crossing(Crossing.SEPARATE, List.of("MISSING fabric-api !", "MISSING lootr !"), lootr(fabric(), "1"), neoforge());
		crossing(Crossing.SEPARATE, List.of("MISSING lib !", "MISSING lootr !"), neoforge().mod("lib", "1").mod("lootr", "1", "lib").adds(BLOCK, "lootr", "a"), fabric().mod("lib", "1"));
	}

	@Test
	void wantsASeparateGameWhenNeoForgeWouldRefuse() {
		crossing(Crossing.SEPARATE, List.of("MISSING create !"), neoforge().mod("create", "6").channel("create:main", "1", "", false), fabric());
		Side flag = neoforge().mod("aether", "1");
		flag.flags.add("aether:sky");
		crossing(Crossing.SEPARATE, List.of("MISSING aether !"), flag, fabric());
		Side map = neoforge().mod("aether", "1");
		map.dataMaps.add("aether:fuel minecraft:item");
		crossing(Crossing.SEPARATE, List.of("MISSING aether !"), map, fabric());
		Side extended = neoforge().mod("create", "6");
		extended.owners.put("CREATE_A", "create");
		extended.enums.add(new Extension("Rarity", "clientbound", List.of("CREATE_A")));
		crossing(Crossing.SEPARATE, List.of("MISSING create !"), extended, fabric());
		// Une énumération qui ne va que vers l'hôte ne regarde pas un ami d'un autre chargeur.
		extended.enums.set(0, new Extension("Rarity", "serverbound", List.of("CREATE_A")));
		crossing(Crossing.OPEN, List.of(), extended, fabric());
	}

	@Test
	void tellsWhichModsOfTheFriendToTurnOff() {
		Side friend = neoforge().mod("create", "6").mod("aether", "1").mod("jade", "1").channel("create:main", "1", "", false).channel("jade:a", "1", "", true);
		friend.flags.add("aether:sky");
		crossing(Crossing.TURN_OFF, List.of("EXTRA aether !", "EXTRA create !"), fabric(), friend);
		// Une installation à part règle tout : ses mods à lui n'y seront pas.
		crossing(Crossing.SEPARATE, List.of("MISSING fabric-api !", "MISSING lootr !"), lootr(fabric(), "1"), friend);
	}

	// ---- Forge ----

	@Test
	void letsForgeInAndOutWhenNothingIsRequired() {
		Side host = forge().adds("minecraft:attribute", "forge", "a").adds("forge:fluid_type", "forge", "b").mod("jade", "1").channel("jade:a", "1", "", true);
		for (Side friend : List.of(fabric(), neoforge(), lootr(fabric(), "1"))) crossing(Crossing.OPEN, List.of(), host, friend);
		// Le jeu d'un ami Forge ne se coupe jamais de lui-même chez un autre chargeur.
		Side friend = forge().mod("create", "6").channel("create:main", "1", "", false);
		crossing(Crossing.OPEN, List.of(), fabric(), friend);
		crossing(Crossing.OPEN, List.of(), neoforge(), friend);
		crossing(Crossing.TURN_OFF, List.of("EXTRA create !"), forge(), neoforge().mod("create", "6").channel("create:main", "1", "", false));
	}

	@Test
	void wantsASeparateGameWhenForgeWouldRefuse() {
		crossing(Crossing.SEPARATE, List.of("MISSING lootr !"), lootr(forge(), "1"), lootr(neoforge(), "1"));
		crossing(Crossing.SEPARATE, List.of("MISSING lootr !"), lootr(neoforge(), "1"), lootr(forge(), "1"));
		crossing(Crossing.SEPARATE, List.of("MISSING create !"), forge().mod("create", "6").channel("create:main", "1", "", false), fabric());
		Side dataPack = forge().mod("aether", "1");
		dataPack.dataMaps.add("aether:moa minecraft:root");
		crossing(Crossing.SEPARATE, List.of("MISSING aether !"), dataPack, fabric());
		// Un registre inventé par un mod n'est pas envoyé à un ami sans Forge.
		Side invented = forge().mod("mekanism", "1").adds("mekanism:gas", "mekanism", "a");
		invented.optional.add("mekanism:gas");
		crossing(Crossing.OPEN, List.of(), invented, fabric());
	}

	@Test
	void followsTheRulesOfForgeBetweenTwoForges() {
		Side create = forge().mod("create", "6").channel("create:main", "1", "", false);
		assertEquals(List.of("MISSING create !"), compare(create, forge()));
		assertEquals(List.of("EXTRA create !"), compare(forge(), create));
		assertEquals(List.of(), compare(create, create));
		assertEquals(List.of("OTHER_VERSION create !"), compare(create, forge().mod("create", "5").channel("create:main", "0", "", false)));
		// L'un des deux n'accepte que sa version ; puis chacun accepte celle de l'autre.
		assertEquals(List.of("OTHER_VERSION create !"), compare(create, forge().mod("create", "5").channel("create:main", "0+", "", false)));
		Side easy = forge().mod("create", "6").channel("create:main", "1+", "", false);
		assertEquals(List.of(), compare(easy, forge().mod("create", "5").channel("create:main", "0+", "", false)));
		assertEquals(List.of(), compare(easy, create));

		Side dataPack = forge().mod("aether", "1");
		dataPack.dataMaps.add("aether:moa minecraft:root");
		assertEquals(List.of("MISSING aether !"), compare(dataPack, forge()));
		assertEquals(List.of(), compare(forge(), dataPack), "en trop chez l'ami, il ne gêne pas");

		Side older = forge().mod("forge", "52.1.0").adds("minecraft:attribute", "forge", "a");
		older.loaderVersion = "52.1.0";
		Side newer = forge().mod("forge", "52.1.22").adds("minecraft:attribute", "forge", "a", "b");
		newer.loaderVersion = "52.1.22";
		assertEquals("Forge", ModCheck.compare(newer.host(), older.friend()).getFirst().name());
	}

	@Test
	void admitsWhenItCannotTell() {
		Side host = neoforge().advised("maybe", "1");
		host.complete = false;
		crossing(Crossing.UNSURE, List.of("ADVISED maybe"), host, fabric());
		assertTrue(ModCheck.compare(host.host(), fabric().friend()).stream().noneMatch(Finding::blocking));
	}
}
