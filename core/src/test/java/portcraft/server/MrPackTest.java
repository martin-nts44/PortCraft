package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import portcraft.mods.GameContent;
import portcraft.mods.ModFiles;
import portcraft.mods.ModSheet;
import portcraft.mods.MrPack;
import portcraft.mods.SheetMod;
import portcraft.server.ServerException.Reason;

@ResourceLock("modrinth")
class MrPackTest {
	private static final byte[] PORTCRAFT = ModFiles.neoforge("portcraft", "1.3.0");

	@TempDir
	Path directory;
	private ModrinthTest.Site site;
	private Path portcraft;

	@BeforeEach
	void open() throws IOException {
		site = new ModrinthTest.Site();
		portcraft = ModFiles.put(directory.resolve("mods"), "portcraft (1).jar", PORTCRAFT);
	}

	@AfterEach
	void close() {
		site.close();
	}

	private SheetMod mod(String id, byte[] content, boolean sha1) {
		if (sha1) {
			JsonObject version = site.publish(id.toUpperCase(java.util.Locale.ROOT), id + ".jar", content, "release", "2026-01-01T00:00:00Z", List.of("neoforge"), List.of("1.21.1"));
			version.getAsJsonArray("files").get(0).getAsJsonObject().getAsJsonObject("hashes").addProperty("sha1", "a".repeat(40));
		}
		return new SheetMod(id, "Mod " + id, "1", "../x.jar", content.length, ModrinthTest.sha512(content), List.of(), null, false);
	}

	private static ModSheet sheet(String loader, String loaderVersion, SheetMod... mods) {
		return new ModSheet(ModSheet.Kind.WORLD, "Alex", "1.21.1", 767, List.of(), loader, loaderVersion, List.of(mods), Map.of(), GameContent.UNKNOWN);
	}

	private MrPack.Written write(ModSheet sheet) throws ServerException {
		return MrPack.write(sheet, "Alex\n§c", portcraft, directory.resolve("paquets"), new Progress());
	}

	@Test
	void writesAPackThatALauncherCanRead() throws Exception {
		byte[] lootr = ModFiles.neoforge("lootr", "1");
		SheetMod known = mod("lootr", lootr, true);
		SheetMod inside = new SheetMod("lootr-lib", "Lib", "1", "", lootr.length, known.sha512(), List.of(), null, false);
		SheetMod unknown = mod("secret", ModFiles.neoforge("secret", "1"), false);
		SheetMod self = mod("portcraft", PORTCRAFT, false);
		MrPack.Written written = write(sheet("neoforge", "21.1.255", known, inside, unknown, self));
		assertEquals("portcraft-1.21.1-neoforge.mrpack", written.file().getFileName().toString());
		assertEquals(List.of(known), written.included().stream().map(MrPack.Included::mod).toList());
		assertEquals(List.of(unknown), written.byHand());

		try (ZipFile zip = new ZipFile(written.file().toFile())) {
			assertEquals(2, zip.size());
			assertArrayEquals(PORTCRAFT, zip.getInputStream(zip.getEntry("overrides/mods/portcraft.jar")).readAllBytes());
			JsonObject index = JsonParser.parseString(new String(zip.getInputStream(zip.getEntry("modrinth.index.json")).readAllBytes(), StandardCharsets.UTF_8))
					.getAsJsonObject();
			assertEquals(1, index.get("formatVersion").getAsInt());
			assertEquals("minecraft", index.get("game").getAsString());
			assertEquals("Portcraft - Alex", index.get("name").getAsString());
			assertEquals("{\"minecraft\":\"1.21.1\",\"neoforge\":\"21.1.255\"}", index.get("dependencies").toString());
			JsonObject file = index.getAsJsonArray("files").get(0).getAsJsonObject();
			assertEquals(1, index.getAsJsonArray("files").size());
			assertEquals("mods/lootr.jar", file.get("path").getAsString());
			assertEquals(lootr.length, file.get("fileSize").getAsInt());
			assertEquals(known.sha512(), file.getAsJsonObject("hashes").get("sha512").getAsString());
			assertEquals("a".repeat(40), file.getAsJsonObject("hashes").get("sha1").getAsString());
			assertEquals("{\"client\":\"required\",\"server\":\"optional\"}", file.get("env").toString());
			assertTrue(file.getAsJsonArray("downloads").get(0).getAsString().startsWith(Modrinth.storage));
		}
		// Le premier reste là.
		assertEquals("portcraft-1.21.1-neoforge-2.mrpack", write(sheet("neoforge", "21.1.255", known)).file().getFileName().toString());
		assertEquals(2, ModFiles.state(directory.resolve("paquets")).size(), "aucun reste");
	}

	@Test
	void leavesOutAPortcraftMadeForAnotherLoader() throws Exception {
		MrPack.Written written = MrPack.write(sheet("forge", "52.1.22"), "Alex", null, directory.resolve("paquets"), new Progress());
		try (ZipFile zip = new ZipFile(written.file().toFile())) {
			assertEquals(1, zip.size());
			String index = new String(zip.getInputStream(zip.getEntry("modrinth.index.json")).readAllBytes(), StandardCharsets.UTF_8);
			assertEquals("{\"minecraft\":\"1.21.1\",\"forge\":\"52.1.22\"}", JsonParser.parseString(index).getAsJsonObject().get("dependencies").toString());
		}
	}

	@Test
	void refusesWhatALauncherCouldNotInstall() {
		for (ModSheet sheet : List.of(sheet("", ""), sheet("neoforge", ""), sheet("rift", "1"), sheet("neoforge", "../../x"), sheet("neoforge", "1\"x"),
				// Le .jar de cet ami ne marche qu'avec NeoForge.
				sheet("fabric", "0.19.3"))) {
			assertEquals(Reason.NOT_AVAILABLE, assertThrows(ServerException.class, () -> write(sheet)).reason(), sheet.toString());
		}
	}
}
