package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import portcraft.server.ModCopy.Candidate;
import portcraft.server.ModrinthTest.Site;
import portcraft.server.ServerException.Reason;

@ResourceLock("modrinth")
class ModCopyTest {
	private static final String CLIENT_TOML = """
			modLoader = "javafml"
			[[mods]]
			modId = "%s"
			displayName = "Carte §cavec détails"
			description = '''
			modId = "faux"
			'''
			[[dependencies.%1$s]]
			modId = "neoforge"
			type = "required"
			side = "CLIENT"
			[[dependencies.%1$s]]
			modId = "minecraft"
			side = "CLIENT" # seulement chez le joueur
			""";

	@TempDir
	Path directory;
	private Path mods;
	private Site site;

	@BeforeEach
	void open() throws IOException {
		mods = Files.createDirectories(directory.resolve("jeu/mods"));
		site = new Site();
	}

	@AfterEach
	void close() {
		site.close();
	}

	private void fabric(String file, String json) throws IOException {
		Files.write(mods.resolve(file), ModrinthTest.jar("fabric.mod.json", json));
	}

	/** Un mod que le catalogue connaît. */
	private void known(String file, String json, String environment) throws IOException {
		byte[] jar = ModrinthTest.jar("fabric.mod.json", json);
		Files.write(mods.resolve(file), jar);
		site.publish("PROJECT" + ModrinthTest.names(mods).size(), file, jar, "release", "2026-01-01T00:00:00Z", List.of("fabric"), List.of("1.21.1"))
				.addProperty("environment", environment);
	}

	/** « oui », « non », suivi de « ? » dans le doute. */
	private Map<String, String> sorted() throws ServerException {
		Map<String, String> answers = new TreeMap<>();
		for (Candidate each : ModCopy.sort(mods, new Progress())) {
			answers.put(each.file().getFileName().toString(), (each.needed() ? "oui" : "non") + (each.sure() ? "" : "?"));
		}
		return answers;
	}

	@Test
	void sortsByWhatFilesAndCatalogueSay() throws Exception {
		fabric("menu.jar", "{\"id\":\"menu\",\"name\":\"Menu\",\"environment\":\"client\"}");
		fabric("droits.jar", "{\"id\":\"droits\",\"environment\":\"server\"}");
		fabric("inconnu.jar", "{\"id\":\"inconnu\"}");
		fabric("portcraft-1.3.0.jar", "{\"id\":\"portcraft\",\"environment\":\"client\"}");
		fabric("autre-nom.jar", "{\"id\":\"portcraft_neoforge\"}");
		known("ombres.jar", "{\"id\":\"ombres\",\"environment\":\"*\"}", "client_only");
		known("recettes.jar", "{\"id\":\"recettes\"}", "client_only_server_optional");
		known("blocs.jar", "{\"id\":\"blocs\"}", "client_and_server");
		known("flou.jar", "{\"id\":\"flou\"}", "unknown");
		Files.write(mods.resolve("carte.jar"), ModrinthTest.jar("META-INF/neoforge.mods.toml", CLIENT_TOML.formatted("carte")));
		Files.write(mods.resolve("kotlin.jar"), ModrinthTest.jar("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nFMLModType: LIBRARY\n"));
		Files.write(mods.resolve("paquet.jar"), ModrinthTest.jar("META-INF/jarjar/metadata.json", "{}"));
		Files.writeString(mods.resolve("casse.jar"), "rien");
		Files.writeString(mods.resolve("eteint.jar.disabled"), "rien");
		Map<String, String> expected = new TreeMap<>(Map.of("menu.jar", "non", "droits.jar", "oui", "inconnu.jar", "oui?", "ombres.jar", "non", "recettes.jar",
				"non?", "blocs.jar", "oui", "flou.jar", "oui?", "carte.jar", "non?", "kotlin.jar", "oui", "paquet.jar", "oui"));
		expected.put("casse.jar", "oui?");
		assertEquals(expected, sorted());

		List<Candidate> all = ModCopy.sort(mods, new Progress());
		assertEquals(List.of("blocs", "Carte avec détails", "casse.jar"), all.stream().map(Candidate::name).limit(3).toList());
		assertEquals("carte", all.get(1).id());
		assertEquals(1, site.requests.stream().distinct().count(), "une seule question pour tout le dossier");
		assertEquals(2, site.requests.size());
	}

	/** Comme Sodium : un mod d'affichage que NeoForge charge comme une bibliothèque, pour préparer l'écran avant tout le reste. */
	@Test
	void leavesOutWhatDrawsBeforeTheGameStarts() throws Exception {
		String library = "Manifest-Version: 1.0\nFMLModType: LIBRARY\n";
		String graphics = "META-INF/services/net.neoforged.neoforgespi.earlywindow.GraphicsBootstrapper";
		String toml = "META-INF/neoforge.mods.toml";
		Files.write(mods.resolve("rendu.jar"), ModrinthTest.jar("META-INF/MANIFEST.MF", library, toml, CLIENT_TOML.formatted("rendu"), graphics, "rendu.Debut"));
		Files.write(mods.resolve("rendu-plus.jar"), ModrinthTest.jar(toml, "[[mods]]\nmodId = \"plus\"\n[[dependencies.plus]]\nmodId = \"rendu\"\ntype = \"required\"\n"));
		Files.write(mods.resolve("boite.jar"), ModrinthTest.jar("META-INF/MANIFEST.MF", library, "META-INF/jarjar/metadata.json", "{}", graphics, "boite.Debut"));
		Files.write(mods.resolve("interface.jar"), ModrinthTest.jar("META-INF/MANIFEST.MF", library, toml, CLIENT_TOML.formatted("interface")));
		Files.write(mods.resolve("langage.jar"), ModrinthTest.jar("META-INF/MANIFEST.MF", library, toml, "[[mods]]\nmodId = \"langage\"\n"));
		assertEquals(new TreeMap<>(Map.of("rendu.jar", "non", "rendu-plus.jar", "non?", "boite.jar", "non?", "interface.jar", "non?", "langage.jar", "oui")), sorted());
	}

	@Test
	void keepsGoingWithoutTheNetwork() throws Exception {
		fabric("menu.jar", "{\"id\":\"menu\",\"environment\":\"client\"}");
		known("ombres.jar", "{\"id\":\"ombres\"}", "client_only");
		site.status = 429;
		assertEquals(Map.of("menu.jar", "non", "ombres.jar", "oui?"), sorted());
		assertEquals(1, site.requests.size());
		assertEquals(List.of(), ModCopy.sort(directory.resolve("absent"), new Progress()));

		Progress cancelled = new Progress();
		cancelled.cancel();
		assertEquals(Reason.CANCELLED, assertThrows(ServerException.class, () -> ModCopy.sort(mods, cancelled)).reason());
	}

	@Test
	void neverLeavesAModWithoutWhatItNeeds() throws Exception {
		fabric("rendu.jar", "{\"id\":\"rendu\",\"provides\":[\"moteur\"],\"environment\":\"client\"}");
		known("rendu-plus.jar", "{\"id\":\"renduplus\",\"depends\":{\"moteur\":\"*\"}}", "client_and_server");
		fabric("rendu-encore.jar", "{\"id\":\"renduencore\",\"depends\":{\"renduplus\":\"*\"}}");
		known("biblio.jar", "{\"id\":\"biblio\"}", "client_only");
		known("monstres.jar", "{\"id\":\"monstres\",\"depends\":{\"biblio\":\"*\",\"minecraft\":\"*\"}}", "client_and_server");
		known("carte.jar", "{\"id\":\"carte\"}", "client_only");
		fabric("carte-plus.jar", "{\"id\":\"carteplus\",\"depends\":{\"carte\":\"*\"}}");
		assertEquals(new TreeMap<>(Map.of("rendu.jar", "non", "rendu-plus.jar", "non", "rendu-encore.jar", "non", "biblio.jar", "oui?", "monstres.jar", "oui",
				"carte.jar", "non", "carte-plus.jar", "non?")), sorted());
	}

	@Test
	void copiesWithoutLosingAnything() throws Exception {
		SavedServer server = new SavedServer("id", "Serveur", Files.createDirectories(directory.resolve("serveur")), Launch.jar("server.jar"), ServerKind.MODS,
				"Fabric", "1.21.1", 2048, true);
		fabric("a.jar", "{\"id\":\"a\",\"version\":\"2\"}");
		fabric("b.jar", "{\"id\":\"b\"}");
		fabric("c.jar", "{\"id\":\"c\"}");
		Files.createDirectories(server.mods());
		Files.copy(mods.resolve("b.jar"), server.mods().resolve("b.jar"));
		Files.write(server.mods().resolve("a-1.jar"), ModrinthTest.jar("fabric.mod.json", "{\"id\":\"a\",\"version\":\"1\"}"));
		Files.writeString(server.mods().resolve("c.jar"), "autre chose");
		Files.writeString(server.mods().resolve("reste.jar"), "à garder");

		List<Path> files = List.of(mods.resolve("a.jar"), mods.resolve("b.jar"), mods.resolve("c.jar"));
		Progress progress = new Progress();
		ModCopy.copy(files, server, progress);
		assertEquals(Progress.Step.COPYING, progress.step());
		assertEquals(List.of("a.jar", "b.jar", "c.jar", "reste.jar"), ModrinthTest.names(server.mods()));
		assertArrayEquals(Files.readAllBytes(mods.resolve("c.jar")), Files.readAllBytes(server.mods().resolve("c.jar")));
		assertEquals(List.of("a-1.jar", "c.jar"), ModrinthTest.names(server.directory().resolve("portcraft-corbeille")));
		assertEquals("autre chose", Files.readString(server.directory().resolve("portcraft-corbeille/c.jar")));
		assertTrue(Files.exists(mods.resolve("a.jar")));

		ServerException e = assertThrows(ServerException.class,
				() -> ModCopy.copy(List.of(mods.resolve("a.jar"), mods.resolve("absent.jar")), server, new Progress()));
		assertEquals(Reason.FILES, e.reason());
		assertEquals(List.of("mods", "portcraft-corbeille"), ModrinthTest.names(server.directory()));
		assertFalse(Files.exists(server.mods().resolve("absent.jar")));
	}
}
