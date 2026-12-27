package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import portcraft.server.Modrinth.Installed;
import portcraft.server.ModrinthTest.Site;
import portcraft.server.ServerException.Reason;

@ResourceLock("modrinth")
class OtherVersionsTest {
	private static final String VIA_VERSION = "P1OZGk5p";
	private static final String VIA_BACKWARDS = "NpvuJQoq";
	private static final String VIA_FABRIC = "YlKdE5VK";
	private static final List<String> PLUGIN = List.of("folia", "paper", "velocity");
	private static final List<String> MOD = List.of("fabric");

	@TempDir
	Path directory;
	private Site site;

	@BeforeEach
	void open() throws IOException {
		site = new Site();
	}

	@AfterEach
	void close() {
		site.close();
	}

	private SavedServer server(ServerKind kind, String brand, String gameVersion) {
		return new SavedServer("id", "Serveur", directory, Launch.jar("server.jar"), kind, brand, gameVersion, 2048, true);
	}

	private SavedServer paper(String gameVersion) {
		return server(ServerKind.PLUGINS, "Paper", gameVersion);
	}

	/** Le même fichier sert de plugin et de mod, comme chez les auteurs, et il est publié deux fois. */
	private byte[] via(String project, String name, String label, String date, String... gameVersions) {
		String id = name.toLowerCase();
		byte[] jar = ModrinthTest.jar("plugin.yml", "name: " + name + "\nversion: \"" + label.replaceAll("\\+.*", "") + "\"\n"
				+ (id.equals("viabackwards") ? "depend: [ViaVersion]\n" : ""),
				"fabric.mod.json", "{\"id\":\"" + id + "\",\"depends\":{\"viafabric\":\">=0.4.14\"}}");
		String type = label.contains("SNAPSHOT") ? "beta" : "release";
		String[] needs = id.equals("viabackwards") ? new String[] {VIA_VERSION} : new String[0];
		for (List<String> loaders : List.of(MOD, PLUGIN)) {
			site.publish(project, name + "-" + label.replaceAll("\\+.*", "") + ".jar", jar, type, date, loaders, List.of(gameVersions), needs)
					.addProperty("version_number", label);
		}
		return jar;
	}

	/** L'état du 24 décembre 2026, en plus court : la version finie de ViaVersion ne connaît pas encore 26.4.1, celle de ViaBackwards si. */
	private void december() {
		via(VIA_VERSION, "ViaVersion", "5.13.2", "2026-12-16T17:00:00Z", "1.21.1", "1.21.11", "26.4");
		via(VIA_VERSION, "ViaVersion", "5.13.3-SNAPSHOT+1179", "2026-12-23T13:25:05Z", "1.21.1", "1.21.11", "26.4", "26.4.1");
		via(VIA_VERSION, "ViaVersion", "5.13.3-SNAPSHOT+1180", "2026-12-23T13:37:07Z", "1.21.1", "1.21.11", "26.4", "26.4.1");
		via(VIA_BACKWARDS, "ViaBackwards", "5.13.2", "2026-12-16T17:51:26Z", "1.21.1", "1.21.11", "26.4", "26.4.1");
		via(VIA_BACKWARDS, "ViaBackwards", "5.13.3-SNAPSHOT+693", "2026-12-23T12:23:12Z", "1.21.1", "1.21.11", "26.4", "26.4.1");
	}

	private void fabric() {
		december();
		byte[] old = ModrinthTest.jar("fabric.mod.json", "{\"id\":\"viafabric\",\"version\":\"0.4.21\"}");
		site.publish(VIA_FABRIC, "ViaFabric-0.4.21.jar", old, "release", "2026-01-01T00:00:00Z", MOD, List.of("26.4.1"), "P7dR8mSH");
		byte[] jar = ModrinthTest.jar("fabric.mod.json", "{\"id\":\"viafabric\",\"depends\":{\"viaversion\":\">=5.0.0\"},\"breaks\":{\"viafabricplus\":\"*\"}}");
		site.publish(VIA_FABRIC, "ViaFabric-0.4.22+207-26.x.jar", jar, "alpha", "2026-12-18T19:28:03Z", MOD, List.of("26.1", "26.4.1"), "P7dR8mSH");
		site.publish("P7dR8mSH", "fabric-api.jar", ModrinthTest.jar("fabric.mod.json", "{\"id\":\"fabric-api\"}"), "release", "2026-12-18T00:00:00Z", MOD,
				List.of("26.4.1"));
	}

	private static Reason reason(Executable work) {
		return assertThrows(ServerException.class, work).reason();
	}

	@Test
	void knowsWhereItWorks() {
		for (String version : Modrinth.VERSIONS) {
			assertTrue(OtherVersions.available(paper(version)), version);
			assertTrue(OtherVersions.available(ServerKind.PLUGINS, "Purpur", version), version);
			boolean followed = Protocols.of(version) >= 774;
			assertEquals(followed, OtherVersions.availableForSolo(version, false), version);
			assertEquals(followed, OtherVersions.available(ServerKind.MODS, "Fabric", version), version);
			assertFalse(OtherVersions.availableForSolo(version, true), version);
			assertFalse(OtherVersions.available(ServerKind.MODS, "NeoForge", version), version);
			assertFalse(OtherVersions.available(ServerKind.HYBRID, "Arclight", version), version);
			assertFalse(OtherVersions.available(ServerKind.VANILLA, "Vanilla", version), version);
		}
		assertFalse(OtherVersions.available(paper(null)));
		assertFalse(OtherVersions.available(paper("27.1")));
		assertFalse(OtherVersions.availableForSolo("27.1", false));
		assertFalse(OtherVersions.available(ServerKind.PLUGINS, "Spigot", "1.21.1"));
	}

	@Test
	void takesTwoVersionsThatGoTogether() throws Exception {
		december();
		SavedServer server = paper("26.4.1");
		Installed installed = OtherVersions.install(server, new Progress());
		assertEquals(List.of("ViaBackwards-5.13.3-SNAPSHOT.jar", "ViaVersion-5.13.3-SNAPSHOT.jar"), ModrinthTest.names(server.plugins()));
		assertFalse(installed.stable());
		assertTrue(installed.declared());
		assertEquals(List.of(), installed.missing());
		assertTrue(OtherVersions.installed(server));

		// Relancer ne retélécharge rien, même si le catalogue reconnaît le fichier comme le mod Fabric.
		site.requests.clear();
		assertEquals(installed.files(), OtherVersions.install(server, new Progress()).files());
		assertTrue(site.requests.stream().noneMatch(request -> request.startsWith("/data")));
		assertFalse(Files.exists(directory.resolve("portcraft-corbeille")));
	}

	@Test
	void waitsWhileOneIsAheadOfTheOther() throws Exception {
		december();
		byte[] ahead = via(VIA_VERSION, "ViaVersion", "5.13.4-SNAPSHOT+1190", "2026-12-24T10:00:00Z", "1.21.1", "26.4", "26.4.1");
		SavedServer server = paper("26.4.1");
		// Le joueur l'avait prise lui-même : elle ne va pas avec le dernier ViaBackwards.
		Files.createDirectories(server.plugins());
		Files.write(server.plugins().resolve("ViaVersion-5.13.4-SNAPSHOT.jar"), ahead);
		assertFalse(OtherVersions.installed(server));
		// La paire d'essai d'avant existe toujours, même là où aucune version finie ne convient.
		OtherVersions.install(server, new Progress());
		assertEquals(List.of("ViaBackwards-5.13.3-SNAPSHOT.jar", "ViaVersion-5.13.3-SNAPSHOT.jar"), ModrinthTest.names(server.plugins()));
		assertEquals(List.of("ViaVersion-5.13.4-SNAPSHOT.jar"), ModrinthTest.names(directory.resolve("portcraft-corbeille")));
	}

	@Test
	void refusesTwoVersionsThatNeverMeet() throws Exception {
		via(VIA_VERSION, "ViaVersion", "5.13.10", "2026-12-24T10:00:00Z", "26.4.1");
		via(VIA_BACKWARDS, "ViaBackwards", "5.13.1", "2026-12-24T10:00:00Z", "26.4.1");
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> OtherVersions.install(paper("26.4.1"), new Progress())));
		// Le plus grand numéro commun l'emporte, et non l'ordre des lettres ni celui des dates.
		via(VIA_VERSION, "ViaVersion", "5.13.9", "2026-12-20T10:00:00Z", "26.4.1");
		via(VIA_BACKWARDS, "ViaBackwards", "5.13.9", "2026-12-20T10:00:00Z", "26.4.1");
		via(VIA_BACKWARDS, "ViaBackwards", "5.13.10-SNAPSHOT+7", "2026-12-19T10:00:00Z", "26.4.1");
		OtherVersions.install(paper("26.4.1"), new Progress());
		assertEquals(List.of("ViaBackwards-5.13.10-SNAPSHOT.jar", "ViaVersion-5.13.10.jar"), ModrinthTest.names(directory.resolve("plugins")));
	}

	@Test
	void prefersAFreshlyFinishedVersion() throws Exception {
		december();
		via(VIA_VERSION, "ViaVersion", "5.13.3", "2026-12-26T10:00:00Z", "26.4.1");
		OtherVersions.install(paper("26.4.1"), new Progress());
		assertEquals(List.of("ViaBackwards-5.13.3-SNAPSHOT.jar", "ViaVersion-5.13.3.jar"), ModrinthTest.names(directory.resolve("plugins")));
	}

	@Test
	void installsInTheGameItself() throws Exception {
		fabric();
		Path mods = directory.resolve("jeu/mods");
		assertFalse(OtherVersions.installedForSolo(mods));
		Installed installed = OtherVersions.installForSolo(mods, "26.4.1", new Progress());
		List<String> all = List.of("ViaBackwards-5.13.3-SNAPSHOT.jar", "ViaFabric-0.4.22+207-26.x.jar", "ViaVersion-5.13.3-SNAPSHOT.jar", "fabric-api.jar");
		assertEquals(all, ModrinthTest.names(mods));
		assertEquals(List.of(), installed.missing());
		assertTrue(OtherVersions.installedForSolo(mods));

		SavedServer server = server(ServerKind.MODS, "Fabric", "26.4.1");
		OtherVersions.install(server, new Progress());
		assertEquals(all, ModrinthTest.names(server.mods()));
		assertTrue(OtherVersions.installed(server));

		site.requests.clear();
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> OtherVersions.installForSolo(mods, "1.21.1", new Progress())));
		assertEquals(Reason.NOT_AVAILABLE, reason(() -> OtherVersions.install(server(ServerKind.MODS, "NeoForge", "1.21.1"), new Progress())));
		assertTrue(site.requests.isEmpty());
	}

	@Test
	void refusesToBreakTheGame() throws Exception {
		fabric();
		Path mods = Files.createDirectories(directory.resolve("mods"));
		Files.write(mods.resolve("plus.jar"), ModrinthTest.jar("fabric.mod.json", "{\"id\":\"viafabricplus\",\"environment\":\"client\"}"));
		assertEquals(Reason.VIA_FABRIC_PLUS, reason(() -> OtherVersions.installForSolo(mods, "26.4.1", new Progress())));
		assertEquals(List.of("plus.jar"), ModrinthTest.names(mods));
		assertTrue(site.requests.isEmpty());
		// Mis de côté, il ne gêne plus.
		Files.move(mods.resolve("plus.jar"), mods.resolve("plus.jar.disabled"));
		OtherVersions.installForSolo(mods, "26.4.1", new Progress());
		assertTrue(OtherVersions.installedForSolo(mods));
	}

	@Test
	void changesNothingWhenADownloadFails() throws Exception {
		december();
		site.publish(VIA_BACKWARDS, "b.jar", ModrinthTest.plugin("ViaBackwards", "9"), "beta", "2026-12-24T12:00:00Z", PLUGIN, List.of("26.4.1"))
				.addProperty("version_number", "5.13.3-SNAPSHOT+999");
		site.files.replaceAll((path, content) -> path.endsWith("/b.jar") ? "piège".getBytes() : content);
		ServerException e = assertThrows(ServerException.class, () -> OtherVersions.install(paper("26.4.1"), new Progress()));
		assertTrue(e.reason() == Reason.CHECKSUM_MISMATCH || e.reason() == Reason.NETWORK, e.toString());
		assertEquals(List.of(), ModrinthTest.names(directory));
		site.status = 429;
		assertEquals(Reason.NETWORK, reason(() -> OtherVersions.install(paper("26.4.1"), new Progress())));
	}

	@Test
	void removesEverythingToTheBin() throws Exception {
		december();
		SavedServer server = paper("26.4.1");
		OtherVersions.install(server, new Progress());
		Files.write(server.plugins().resolve("home.jar"), ModrinthTest.plugin("Home", "1"));
		Files.write(server.plugins().resolve("tab.jar"), ModrinthTest.jar("plugin.yml", "name: TAB\ndepend: [ViaVersion]"));
		assertEquals(List.of("ViaBackwards-5.13.3-SNAPSHOT.jar", "ViaVersion-5.13.3-SNAPSHOT.jar"), OtherVersions.remove(server));
		// Un plugin du joueur reste, même s'il se servait de ViaVersion.
		assertEquals(List.of("home.jar", "tab.jar"), ModrinthTest.names(server.plugins()));
		assertEquals(List.of("ViaBackwards-5.13.3-SNAPSHOT.jar", "ViaVersion-5.13.3-SNAPSHOT.jar"), ModrinthTest.names(directory.resolve("portcraft-corbeille")));
		assertFalse(OtherVersions.installed(server));
		assertEquals(List.of(), OtherVersions.remove(server));
	}

	@Test
	void removesModsThatCouldNotStartWithout() throws Exception {
		fabric();
		Path mods = directory.resolve("mods");
		OtherVersions.installForSolo(mods, "26.4.1", new Progress());
		Files.write(mods.resolve("plus.jar"), ModrinthTest.jar("fabric.mod.json", "{\"id\":\"vbplus\",\"depends\":{\"viabackwards\":\"*\"}}"));
		Files.write(mods.resolve("encore.jar"), ModrinthTest.jar("fabric.mod.json", "{\"id\":\"encore\",\"name\":\"Encore\",\"depends\":{\"vbplus\":\"*\"}}"));
		Files.write(mods.resolve("plus-tard.jar.disabled"), ModrinthTest.jar("fabric.mod.json", "{\"id\":\"tard\",\"depends\":{\"viafabric\":\"*\"}}"));
		// À dire avant de retirer ; un mod éteint n'empêche rien.
		assertEquals(List.of("Encore", "plus.jar"), OtherVersions.alsoRemovedForSolo(mods));
		assertEquals(List.of(), OtherVersions.alsoRemovedForSolo(directory.resolve("absent")));
		assertEquals(5, OtherVersions.removeForSolo(mods).size());
		assertEquals(List.of("fabric-api.jar", "plus-tard.jar.disabled"), ModrinthTest.names(mods));
	}

	@Test
	void namesWhatFriendsNeverNeed() {
		for (String id : List.of("viaversion", "ViaFabric", "viabackwards", "viarewind", "viafabric-mc26-4", "viafabric-mc12111")) assertTrue(OtherVersions.hostOnly(id), id);
		for (String id : List.of("viafabricplus", "fabric-api", "sodium", "")) assertFalse(OtherVersions.hostOnly(id), id);
	}

	private static final List<Integer> AROUND = List.of(776, 777, 778, 779);
	private static final String VERSION_KEYS = "com/viaversion/viaversion/bukkit/providers/PaperKeyExchangeVersionProvider.class";
	private static final String FABRIC_ACCOUNTS = "com/viaversion/fabric/common/provider/FabricSessionAuthenticationProvider.class";
	private static final String FABRIC_KEYS = "com/viaversion/fabric/common/provider/FabricKeyExchangeVersionProvider.class";

	private void viaVersion(String version, String... proof) throws IOException {
		Files.createDirectories(directory.resolve("plugins"));
		Files.write(directory.resolve("plugins/via.jar"), withProof("plugin.yml", "name: ViaVersion\nversion: '" + version + "'\n", proof));
	}

	private static byte[] withProof(String name, String content, String... proof) {
		List<String> entries = new ArrayList<>(List.of(name, content));
		for (String each : proof) entries.addAll(List.of(each, ""));
		return ModrinthTest.jar(entries.toArray(String[]::new));
	}

	private void paperBuild(String version) throws IOException {
		Files.writeString(directory.resolve("version_history.json"), "{\"oldVersion\":\"1.21.1-133-3cb8529 (MC: 1.21.1)\",\"currentVersion\":\"" + version + "\"}");
	}

	@Test
	void aPluginServerPromisesOnlyWhatHolds() throws Exception {
		viaVersion("5.13.3-SNAPSHOT", VERSION_KEYS);
		paperBuild("26.4.1-88-9268682 (MC: 26.4.1)");
		assertEquals(AROUND, OtherVersions.promised(paper("26.4.1"), AROUND));
		assertEquals(AROUND, OtherVersions.promised(paper("1.21.1"), AROUND));
		// Paper 26.4 n'est plus mis à jour : il refuse 26.4.1 quoi qu'en dise ViaVersion.
		assertEquals(List.of(776, 777, 778), OtherVersions.promised(paper("26.4"), AROUND));

		List<Integer> without = List.of(776, 777, 779);
		for (String build : List.of("26.4.1-72-abcdef0 (MC: 26.4.1)", "26.4.1-DEV-abcdef0 (MC: 26.4.1)", "26.4-88-abcdef0 (MC: 26.4)", "")) {
			paperBuild(build);
			assertEquals(without, OtherVersions.promised(paper("26.4.1"), AROUND), build);
		}
		Files.delete(directory.resolve("version_history.json"));
		assertEquals(without, OtherVersions.promised(paper("26.4.1"), AROUND));
		paperBuild("26.4.1-73-abcdef0 (MC: 26.4.1)");
		assertEquals(AROUND, OtherVersions.promised(paper("26.4.1"), AROUND));
		// Purpur a ses propres numéros : rien ne dit s'il a la correction.
		assertEquals(without, OtherVersions.promised(server(ServerKind.PLUGINS, "Purpur", "26.4.1"), AROUND));

		viaVersion("5.13.2", VERSION_KEYS);
		assertEquals(without, OtherVersions.promised(paper("26.4.1"), AROUND));
		// Les premiers essais de la 5.13.3 n'avaient pas encore la correction.
		viaVersion("5.13.3-SNAPSHOT");
		assertEquals(without, OtherVersions.promised(paper("26.4.1"), AROUND));
		viaVersion("5.14.0");
		assertEquals(AROUND, OtherVersions.promised(paper("26.4.1"), AROUND));
		// Version du serveur inconnue : rien de sûr à partir de 26.4.
		assertEquals(List.of(776, 777), OtherVersions.promised(paper(null), AROUND));
	}

	@Test
	void fabricPromisesOnlyWhatHolds() throws Exception {
		SavedServer server = server(ServerKind.MODS, "Fabric", "26.4.1");
		Path file = Files.createDirectories(server.mods()).resolve("viafabric.jar");
		for (Object[] each : new Object[][] {
				{"0.4.22+207-26.x", new String[] {FABRIC_ACCOUNTS, FABRIC_KEYS}, AROUND, AROUND},
				// Sorti avant 26.4.1.
				{"0.4.22+203-26.x", new String[] {FABRIC_ACCOUNTS}, List.of(776, 777, 779), AROUND},
				{"0.4.21", new String[0], List.of(779), List.of(776, 777)},
				{"0.5.0", new String[0], AROUND, AROUND}}) {
			Files.write(file, withProof("fabric.mod.json", "{\"id\":\"viafabric\",\"version\":\"" + each[0] + "\"}", (String[]) each[1]));
			assertEquals(each[2], OtherVersions.promised(server, AROUND), each[0].toString());
			assertEquals(each[2], OtherVersions.promisedForSolo(server.mods(), "26.4.1", AROUND), each[0].toString());
			assertEquals(each[3], OtherVersions.promisedForSolo(server.mods(), "1.21.11", AROUND), each[0].toString());
		}
		// Rien n'est perdu entre versions d'avant 26.4.
		assertEquals(List.of(774, 777), OtherVersions.promisedForSolo(directory.resolve("absent"), "1.21.11", List.of(774, 777, 778)));
		assertEquals(List.of(767), OtherVersions.promised(server(ServerKind.VANILLA, "Vanilla", "1.21.1"), List.of(767)));
	}
}
