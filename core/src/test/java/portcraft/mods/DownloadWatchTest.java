package portcraft.mods;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.UserDefinedFileAttributeView;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import portcraft.mods.DownloadWatch.Arrival;
import portcraft.mods.DownloadWatch.Match;
import portcraft.mods.DownloadWatch.Place;
import portcraft.server.ModCatalog;
import portcraft.server.ServerException;
import portcraft.server.ServerException.Reason;

class DownloadWatchTest {
	private static final byte[] GOOD = ModFiles.fabric("lootr", "1.10");
	/** Même mod, même version, autre fichier. */
	private static final byte[] COPY = ModFiles.fabric("lootr", "1.10", "\"license\":\"MIT\"");
	private static final String CURSEFORGE = "https://mediafilez.forgecdn.net/files/8767/509/lootr.jar";

	@TempDir
	Path directory;
	private Path downloads;
	private SheetMod wanted;

	@BeforeEach
	void prepare() throws IOException {
		downloads = Files.createDirectories(directory.resolve("Téléchargements"));
		Path host = ModFiles.put(directory, "hote", GOOD);
		wanted = new SheetMod("lootr", "Lootr", "1.10", "../piege.jar", GOOD.length, ModCatalog.hash(host), List.of(), new Origin(1, 2, "lootr"), false);
	}

	private DownloadWatch watch() throws ServerException {
		return DownloadWatch.mod(downloads, wanted, "fabric");
	}

	private Path receive(String name, byte[] content, String from) throws IOException {
		Path file = ModFiles.put(downloads, name, content);
		if (from != null) mark(file, "[ZoneTransfer]\r\nZoneId=3\r\nReferrerUrl=https://www.curseforge.com/\r\nHostUrl=" + from + "\r\n");
		return file;
	}

	private static void mark(Path file, String text) throws IOException {
		UserDefinedFileAttributeView view = Files.getFileAttributeView(file, UserDefinedFileAttributeView.class);
		assumeTrue(view != null, "ce disque ne garde pas la provenance");
		view.write("Zone.Identifier", java.nio.ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8)));
	}

	/** Un fichier n'est lu que s'il n'a pas grossi depuis la fois d'avant. */
	private static List<Arrival> next(DownloadWatch watch) throws ServerException {
		assertEquals(List.of(), watch.look());
		return watch.look();
	}

	@Test
	void findsTheFileOfTheHostWhateverItsName() throws Exception {
		receive("avant.jar", GOOD, CURSEFORGE);
		DownloadWatch watch = watch();
		assertEquals(List.of(), next(watch), "arrivé avant le clic");
		receive("photo.png", GOOD, CURSEFORGE);
		receive("autre-mod.jar", ModFiles.fabric("autre", "1"), CURSEFORGE);
		Path file = receive("nimporte (1).jar", GOOD, CURSEFORGE);
		List<Arrival> arrivals = next(watch);
		assertEquals(List.of(new Arrival(file, Match.SAME_FILE, Place.CURSEFORGE, "mediafilez.forgecdn.net", GOOD.length, wanted.sha512())), arrivals);
		assertTrue(arrivals.getFirst().trusted());
		assertEquals(List.of(), next(watch), "donné une seule fois");
	}

	@Test
	void findsAgainWhatArrivedWhileThePlayerWasElsewhere() throws Exception {
		receive("avant.jar", GOOD, CURSEFORGE);
		DownloadWatch watch = watch();
		receive("pendant.jar", GOOD, CURSEFORGE);
		assertEquals(1, next(watch).size());
		assertEquals(List.of(), next(watch));
		DownloadWatch again = watch.again();
		receive("apres.jar", COPY, CURSEFORGE);
		assertEquals(List.of("apres.jar", "pendant.jar"), next(again).stream().map(arrival -> arrival.file().getFileName().toString()).sorted().toList());
	}

	@Test
	void asksThePlayerWhenTheVersionIsUnknown() throws Exception {
		SheetMod vague = new SheetMod("lootr", "Lootr", "", "", 0, "", List.of(), null, false);
		DownloadWatch watch = DownloadWatch.mod(downloads, vague, "fabric");
		Arrival arrival = watch.examine(receive("a.jar", GOOD, CURSEFORGE));
		assertEquals(Match.SAME_MOD, arrival.match());
		assertTrue(arrival.fits());
		assertFalse(arrival.trusted(), "le joueur doit confirmer, même si le site est connu");
		Path waiting = directory.resolve("attente");
		assertThrows(ServerException.class, () -> DownloadWatch.keep(arrival, waiting, false));
		assertTrue(Files.exists(DownloadWatch.keep(arrival, waiting, true)));
		assertEquals(Match.OTHER, watch.examine(receive("autre.jar", ModFiles.fabric("autre", "1"), CURSEFORGE)).match());
		// Un fichier qui ne dit pas sa version, comme « ${version} ».
		assertEquals(Match.SAME_MOD, watch().examine(receive("b.jar", ModFiles.fabric("lootr", "${version}"), CURSEFORGE)).match());
	}

	@Test
	void waitsForTheEndOfTheDownload() throws Exception {
		DownloadWatch watch = watch();
		receive("a.jar", new byte[0], null);
		receive("b.jar", Arrays.copyOf(GOOD, GOOD.length - 40), null);
		receive("c.jar", GOOD, null);
		ModFiles.put(downloads, "c.jar.part", new byte[3]);
		assertEquals(List.of(), next(watch));
		receive("b.jar", GOOD, null);
		assertEquals(List.of("b.jar"), next(watch).stream().map(arrival -> arrival.file().getFileName().toString()).toList());
		Files.delete(downloads.resolve("c.jar.part"));
		assertEquals(1, watch.look().size());
	}

	@Test
	void tellsWhyAFileIsNotTheRightOne() throws Exception {
		DownloadWatch watch = watch();
		Arrival copy = watch.examine(receive("copie.jar", COPY, CURSEFORGE));
		assertEquals(Match.SAME_VERSION, copy.match());
		assertTrue(copy.trusted());
		Arrival older = watch.examine(receive("vieux.jar", ModFiles.fabric("lootr", "1.9"), CURSEFORGE));
		assertEquals(Match.OTHER_VERSION, older.match());
		assertFalse(older.trusted());
		assertEquals(Reason.OTHER_JAR, assertThrows(ServerException.class, () -> DownloadWatch.keep(older, directory.resolve("attente"), true)).reason());
		assertEquals(Match.OTHER, watch.examine(receive("autre.jar", ModFiles.fabric("autre", "1.10"), CURSEFORGE)).match());
		assertEquals(Match.OTHER, watch.examine(receive("neo.jar", ModFiles.neoforge("lootr", "1.10"), CURSEFORGE)).match(), "un autre chargeur");
		assertNull(watch.examine(receive("page.jar", "<html>".getBytes(), CURSEFORGE)));
		assertNull(watch.examine(downloads.resolve("absent.jar")));
		// L'empreinte annoncée par l'hôte ne suffit pas : le contenu doit être celui qu'il dit.
		byte[] other = ModFiles.fabric("espion", "1.10");
		Path file = receive("espion.jar", other, CURSEFORGE);
		SheetMod liar = new SheetMod("lootr", "Lootr", "1.10", "", other.length, ModCatalog.hash(file), List.of(), null, false);
		assertEquals(Match.OTHER, DownloadWatch.mod(downloads, liar, "fabric").examine(file).match());
	}

	@ParameterizedTest
	@CsvSource(nullValues = "null", value = { CURSEFORGE + ",CURSEFORGE", "https://www.curseforge.com/x,CURSEFORGE", "https://FORGECDN.net/x,CURSEFORGE",
			"https://edge.forgecdn.net:443/x,CURSEFORGE", "https://cdn.modrinth.com/data/x.jar,MODRINTH", "https://fauxforgecdn.net/x,OTHER",
			"https://forgecdn.net.exemple.com/x,OTHER", "https://exemple.com/www.curseforge.com/x,OTHER", "https://exemple.com?a=.forgecdn.net,OTHER",
			"http://edge.forgecdn.net/x,OTHER", "https://www.curseforge.com@exemple.com/x,OTHER", "https://cdn.discordapp.com/x.jar,OTHER",
			"about:internet,UNKNOWN", "null,UNKNOWN" })
	void looksAtWhereTheFileComesFrom(String from, Place place) throws Exception {
		Arrival arrival = watch().examine(receive("a.jar", GOOD, from));
		assertEquals(place, arrival.place());
		assertEquals(place == Place.CURSEFORGE || place == Place.MODRINTH, arrival.trusted());
		Path waiting = directory.resolve("attente");
		if (!arrival.trusted()) {
			assertEquals(Reason.OTHER_JAR, assertThrows(ServerException.class, () -> DownloadWatch.keep(arrival, waiting, false)).reason());
			assertFalse(Files.exists(waiting));
		}
		assertTrue(Files.exists(DownloadWatch.keep(arrival, waiting, true)));
	}

	@Test
	void showsTheNameOfTheOtherSite() throws Exception {
		assertEquals("exemple.com", watch().examine(receive("a.jar", GOOD, "https://Exemple.com/a.jar")).site());
		assertEquals("", watch().examine(receive("b.jar", GOOD, null)).site());
	}

	@Test
	void copiesTheFileWithoutTouchingThePlayersOwn() throws Exception {
		Path file = receive("lootr.jar", GOOD, CURSEFORGE);
		Arrival arrival = watch().examine(file);
		Path waiting = directory.resolve("attente");
		ModFiles.put(waiting, "lootr.jar", COPY);
		Path kept = DownloadWatch.keep(arrival, waiting, false);
		assertEquals("lootr (2).jar", kept.getFileName().toString());
		assertArrayEquals(GOOD, Files.readAllBytes(kept));
		assertEquals(kept, DownloadWatch.keep(arrival, waiting, false), "déjà copié");
		assertArrayEquals(GOOD, Files.readAllBytes(file));

		Files.write(file, COPY);
		assertEquals(Reason.CHECKSUM_MISMATCH, assertThrows(ServerException.class, () -> DownloadWatch.keep(arrival, directory.resolve("autre"), false)).reason());
		assertEquals(Map.of(), ModFiles.state(directory.resolve("autre")), "aucun reste");
	}

	@Test
	void alsoWaitsForAnythingForAServer() throws Exception {
		DownloadWatch watch = DownloadWatch.any(downloads);
		receive("home.jar", ModFiles.jar("plugin.yml", "name: Home\nversion: 1\nmain: a.B\n"), CURSEFORGE);
		Arrival arrival = next(watch).getFirst();
		assertEquals(Match.ANY, arrival.match());
		assertTrue(arrival.trusted());
		assertTrue(Files.exists(DownloadWatch.keep(arrival, directory.resolve("attente"), false)));
		receive("inconnu.jar", GOOD, null);
		assertFalse(next(watch).getFirst().trusted());
	}

	@Test
	void findsTheRealFolderOfWindows() {
		Map<String, String> variables = Map.of("UserProfile", "C:\\Users\\Zoé");
		// Tel que l'écrit « reg export », sur plusieurs lignes.
		String moved = "Windows Registry Editor Version 5.00\r\n\r\n[HKEY_CURRENT_USER\\…]\r\n\"Personal\"=hex(2):41,00,\\\r\n  00,00\r\n"
				+ "\"{374DE290-123F-4565-9164-39C4925E467B}\"=hex(2):" + hex("%USERPROFILE%\\Reçus\0").replaceFirst("(.{40}),", "$1,\\\\\r\n  ") + "\r\n\r\n";
		assertEquals(Path.of("C:\\Users\\Zoé\\Reçus"), DownloadWatch.registry(moved, variables));
		assertEquals(Path.of("D:\\Téléchargements été"),
				DownloadWatch.registry("\"{374DE290-123F-4565-9164-39C4925E467B}\"=\"D:\\\\Téléchargements été\"\r\n", variables));
		assertNull(DownloadWatch.registry("\"Personal\"=\"D:\\\\x\"\r\n", variables));
	}

	private static String hex(String text) {
		return java.util.HexFormat.ofDelimiter(",").formatHex(text.getBytes(StandardCharsets.UTF_16LE));
	}

	@Test
	void findsTheRealFolderOfLinux() {
		Path home = Path.of("/home/zoe");
		assertEquals(home.resolve("Téléchargements"), DownloadWatch.userDirs("# commentaire\nXDG_DOWNLOAD_DIR=\"$HOME/Téléchargements\"\n", home));
		assertEquals(Path.of("/mnt/gros disque"), DownloadWatch.userDirs("XDG_DESKTOP_DIR=\"$HOME/Bureau\"\nXDG_DOWNLOAD_DIR=\"/mnt/gros disque/\"", home));
		assertNull(DownloadWatch.userDirs("#XDG_DOWNLOAD_DIR=\"$HOME/x\"", home));
	}

	@Test
	void findsTheFolderOfThisPc() {
		assertTrue(DownloadWatch.downloads().isAbsolute());
	}
}
