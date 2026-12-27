package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import portcraft.mods.CurseForgePages;
import portcraft.mods.Finding;
import portcraft.mods.Finding.Kind;
import portcraft.mods.LocalMod;
import portcraft.mods.ModFiles;
import portcraft.mods.ModSources;
import portcraft.mods.ModSources.Source;
import portcraft.mods.ModSources.Way;
import portcraft.mods.Origin;
import portcraft.mods.SheetMod;
import portcraft.server.ServerException.Reason;

@ResourceLock("modrinth")
class ModSourcesTest {
	private static final byte[] LOOTR = ModFiles.fabric("lootr", "1.10");
	private static final String DATE = "2026-01-01T00:00:00Z";

	@TempDir
	Path directory;
	private ModrinthTest.Site site;

	@BeforeEach
	void open() throws IOException {
		site = new ModrinthTest.Site();
	}

	@AfterEach
	void close() {
		site.close();
	}

	private JsonObject publish(String project, String file, byte[] content, String label, String loader, String gameVersion) {
		JsonObject version = site.publish(project, file, content, "release", DATE, List.of(loader), List.of(gameVersion));
		version.addProperty("version_number", label);
		return version;
	}

	private static SheetMod mod(String id, String version, byte[] content, Origin origin) {
		return new SheetMod(id, "Nom donné par l'hôte", version, "../../piege.jar", content.length, ModrinthTest.sha512(content), List.of(), origin, false);
	}

	private static Finding missing(SheetMod mod) {
		return new Finding(Kind.MISSING, true, mod, null);
	}

	private static Map<Finding, Source> find(Finding... findings) throws ServerException {
		return ModSources.find(List.of(findings), "fabric", "1.21.1", new Progress());
	}

	private static Source find(SheetMod mod) throws ServerException {
		return find(missing(mod)).values().iterator().next();
	}

	@Test
	void prefersTheVeryFileOfTheHost() throws Exception {
		publish("AAAAAAAA", "lootr-1.10.jar", LOOTR, "fabric-1.10", "fabric", "1.21.1");
		byte[] other = ModFiles.fabric("carry", "2.0");
		publish("BBBBBBBB", "carry.jar", other, "2.0", "fabric", "1.21");
		site.search = """
				{"hits":[{"project_id":"AAAAAAAA","slug":"lootr","title":"Lootr","author":"noobanidus","license":"MIT","downloads":5000000}],"total_hits":1}""";
		Map<Finding, Source> found = find(missing(mod("lootr", "1.10", LOOTR, new Origin(1, 2, "lootr"))), missing(mod("carry", "2.0", other, null)));
		assertEquals(2, site.requests.size(), "une demande pour les fichiers, une pour les projets : " + site.requests);
		Source lootr = found.values().iterator().next();
		assertEquals(Way.MODRINTH, lootr.way());
		assertEquals("Lootr", lootr.project().title(), "le titre ne vient pas de l'hôte");
		assertEquals("noobanidus", lootr.project().author());
		assertEquals("https://modrinth.com/project/lootr", lootr.page());
		assertTrue(lootr.automatic());
		assertTrue(lootr.declared());
		assertFalse(lootr.littleKnown());
		Source carry = List.copyOf(found.values()).getLast();
		assertNull(carry.project());
		assertTrue(carry.littleKnown(), "Modrinth n'en dit rien");
		assertFalse(carry.declared(), "annoncé pour une autre version du jeu");
		assertEquals("https://modrinth.com/project/BBBBBBBB", carry.page());

		Path folder = directory.resolve("attente");
		Path file = ModSources.download(lootr, folder, new Progress());
		assertEquals("lootr-1.10.jar", file.getFileName().toString());
		int requests = site.requests.size();
		assertEquals(file, ModSources.download(lootr, folder, new Progress()));
		assertEquals(requests, site.requests.size(), "déjà là : rien à télécharger");
	}

	@Test
	void asksNothingWhenTheModIsAlreadyHere() throws Exception {
		LocalMod asleep = new LocalMod("lootr", "Lootr", "1.10", Path.of("mods/lootr.jar.disabled"), false);
		Finding disabled = new Finding(Kind.DISABLED, true, mod("lootr", "1.10", LOOTR, null), asleep);
		Finding extra = new Finding(Kind.EXTRA, true, null, asleep);
		Finding settings = new Finding(Kind.SETTINGS, true, mod("a", "1", LOOTR, null), asleep);
		Finding portcraft = missing(mod("Portcraft", "9", LOOTR, null));
		Finding advised = new Finding(Kind.ADVISED, false, mod("lootr", "1.10", LOOTR, null), asleep);
		Map<Finding, Source> found = find(disabled, extra, settings, portcraft, advised);
		assertEquals(Way.HERE, found.get(disabled).way());
		assertEquals(Way.HERE, found.get(advised).way());
		assertEquals(2, found.size());
		assertEquals(List.of(), site.requests);
	}

	@Test
	void acceptsAnotherCopyOfTheSameVersion() throws Exception {
		byte[] copy = ModFiles.fabric("lootr", "1.10", "\"license\":\"MIT\"");
		publish("lootr-court", "lootr-1.9.jar", ModFiles.fabric("lootr", "1.9"), "1.9", "fabric", "1.21.1");
		publish("lootr-court", "beta.jar", ModFiles.fabric("lootr", "1.10-beta"), "1.10-beta", "fabric", "1.21.1");
		publish("lootr-court", "trop.jar", ModFiles.fabric("lootr", "1.10.1"), "1.10.1", "fabric", "1.21.1");
		publish("lootr-court", "neo.jar", copy, "1.10", "neoforge", "1.21.1");
		publish("lootr-court", "vieux.jar", copy, "1.10", "fabric", "1.20.1");
		publish("lootr-court", "lootr-fabric.jar", copy, "fabric-1.21.1-v1.10", "fabric", "1.21.1");
		Source source = find(mod("lootr", "1.10", LOOTR, new Origin(1, 2, "lootr-court")));
		assertEquals(Way.MODRINTH_COPY, source.way());
		assertEquals("lootr-fabric.jar", source.file().file());
		assertTrue(site.requests.get(1).startsWith("/v2/project/lootr-court/version?loaders=%5B%22fabric%22%5D&game_versions=%5B%221.21.1%22%5D"), site.requests.get(1));
		assertTrue(Files.exists(ModSources.download(source, directory, new Progress())));
	}

	@Test
	void triesTheIdentifierToo() throws Exception {
		publish("lootr", "l.jar", ModFiles.fabric("lootr", "1.10", "\"x\":1"), "1.10", "fabric", "1.21.1");
		assertEquals(Way.MODRINTH_COPY, find(mod("lootr", "1.10", LOOTR, new Origin(1, 2, "nom-inconnu"))).way());
	}

	@Test
	void refusesAFileThatIsNotTheModItClaims() throws Exception {
		// L'empreinte d'un vrai fichier de Modrinth, annoncée sous le nom d'un autre mod.
		publish("AAAAAAAA", "espion.jar", ModFiles.fabric("espion", "1"), "1", "fabric", "1.21.1");
		Source liar = find(mod("lootr", "1.10", ModFiles.fabric("espion", "1"), null));
		assertEquals(Way.MODRINTH, liar.way());
		assertEquals(Reason.CHECKSUM_MISMATCH, assertThrows(ServerException.class, () -> ModSources.download(liar, directory, new Progress())).reason());
		// Un projet de Modrinth qui porte le même nom, pour tout autre chose.
		publish("carry", "carry.jar", ModFiles.fabric("carry-autre", "2.0"), "2.0", "fabric", "1.21.1");
		Source homonym = find(mod("carry", "2.0", LOOTR, null));
		assertEquals(Way.MODRINTH_COPY, homonym.way());
		assertEquals(Reason.CHECKSUM_MISMATCH, assertThrows(ServerException.class, () -> ModSources.download(homonym, directory, new Progress())).reason());
		assertEquals(Map.of(), ModFiles.state(directory), "rien ne reste");

		// Déjà là, il sert peut-être à un autre changement.
		ModFiles.put(directory, "espion.jar", ModFiles.fabric("espion", "1"));
		assertThrows(ServerException.class, () -> ModSources.download(liar, directory, new Progress()));
		assertTrue(Files.exists(directory.resolve("espion.jar")));
	}

	@Test
	void ignoresSuspectAnswers() throws Exception {
		JsonObject version = publish("AAAAAAAA", "a.jar", LOOTR, "1.10", "fabric", "1.21.1");
		JsonObject file = version.getAsJsonArray("files").get(0).getAsJsonObject();
		file.addProperty("url", "https://exemple.com/a.jar");
		assertEquals(Way.SEARCH, find(mod("lootr", "1.10", LOOTR, null)).way());
		file.addProperty("url", Modrinth.storage + "a.jar");
		file.addProperty("filename", "../a.jar");
		assertEquals(Way.SEARCH, find(mod("lootr", "1.10", LOOTR, null)).way());
	}

	@Test
	void opensThePageOfCurseForgeOtherwise() throws Exception {
		assertPage(Way.CURSEFORGE_FILE, "https://www.curseforge.com/minecraft/mc-mods/shrink_/download/8767509", new Origin(360203, 8767509, "shrink_"));
		assertPage(Way.CURSEFORGE_PROJECT, "https://www.curseforge.com/projects/360203", new Origin(360203, 8767509, ""));
		assertPage(Way.CURSEFORGE_PROJECT, "https://www.curseforge.com/minecraft/mc-mods/lootr", new Origin(360203, 0, "lootr"));
		assertPage(Way.SEARCH, "https://www.curseforge.com/minecraft/search?class=mc-mods&page=1&pageSize=20&sortBy=relevancy&version=1.21.1&gameVersionTypeId=4"
				+ "&search=Nom%20donn%C3%A9%20par%20l%27h%C3%B4te", new Origin(-1, 5, "../x"));
		assertEquals(Reason.NOT_AVAILABLE, assertThrows(ServerException.class,
				() -> ModSources.download(find(mod("lootr", "1.10", LOOTR, null)), directory, new Progress())).reason());
		SheetMod nameless = new SheetMod("", "", "", "", 1, "", List.of(), null, false);
		assertEquals(Way.BY_HAND, find(nameless).way());
		assertTrue(site.requests.stream().noneMatch(request -> request.contains("curseforge")), "aucune demande à CurseForge");
	}

	private static void assertPage(Way way, String page, Origin origin) throws ServerException {
		Source source = find(mod("lootr", "1.10", LOOTR, origin));
		assertEquals(way, source.way());
		assertEquals(page, source.page());
		assertTrue(source.browser());
		assertFalse(source.automatic());
	}

	@Test
	void neverLetsAHostChooseAnAddress() {
		for (String slug : List.of("a/b", "..", "A", "é", "a?b", "a#b", "a%2f", "", "x".repeat(101))) {
			assertNull(CurseForgePages.file(new Origin(1, 1, slug)), slug);
			assertEquals("https://www.curseforge.com/projects/1", CurseForgePages.project(new Origin(1, 1, slug)));
		}
		assertNull(CurseForgePages.project(new Origin(0, 1, "")));
		assertNull(CurseForgePages.file(null));
		String search = CurseForgePages.search("a&class=x\n/é".repeat(30), true, "paper", "1.21.1");
		assertTrue(search.startsWith("https://www.curseforge.com/minecraft/search?class=bukkit-plugins&page=1&pageSize=20&sortBy=relevancy&version=1.21.1&search=a%26class%3Dx%20%2F%C3%A9"), search);
		assertTrue(search.length() < 500);
	}

	@Test
	void saysWhenModrinthIsDown() {
		site.status = 500;
		assertEquals(Reason.NETWORK, assertThrows(ServerException.class, () -> find(mod("lootr", "1.10", LOOTR, null))).reason());
	}
}
