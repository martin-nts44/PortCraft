package portcraft.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ModOriginsTest {
	private static final String SHA1 = "a817f226".repeat(5);

	@TempDir
	Path game;

	private void write(String name, String text) throws IOException {
		Path file = game.resolve(name);
		Files.createDirectories(file.getParent());
		Files.writeString(file, text);
	}

	private Origin of(String jar, long size, String sha1) {
		return ModOrigins.read(game).of(game.resolve("mods").resolve(jar), new HashCache.Hashes("", sha1, size));
	}

	@Test
	void saysNothingWithoutALauncher() {
		assertNull(of("a.jar", 1, SHA1));
	}

	// ---- Prism et packwiz ----

	@Test
	void readsPrismCards() throws IOException {
		write("mods/.index/exemple_mod.pw.toml", """
				filename = 'Exemple-1.0.jar'
				name = 'Exemple = [faux]'
				side = 'both'
				x-prismlauncher-loaders = [ 'neoforge' ]

				[download]
				hash = '%s'
				hash-format = 'sha1'
				mode = 'metadata:curseforge'

				[update.curseforge]
				file-id = 3509043
				project-id = 327154
				""".formatted(SHA1));
		Origin origin = new Origin(327154, 3509043, "exemple_mod");
		assertEquals(origin, of("Exemple-1.0.jar", 5, SHA1));
		assertEquals(origin, of("exemple-1.0.jar.disabled", 5, SHA1));
		// Un autre fichier sous le même nom : la fiche est périmée.
		assertNull(of("Exemple-1.0.jar", 5, "0".repeat(40)));
		assertNull(of("Exemple-1.1.jar", 5, SHA1));
	}

	@Test
	void readsDoubleQuotesAndSkipsDamagedCards() throws IOException {
		write("mods/.index/a.pw.toml", "filename = \"a.jar\"\n[download]\nhash-format = \"sha1\"\nhash = \"" + SHA1 + "\"\n[update.curseforge]\nfile-id = 2\nproject-id = 1\n");
		write("mods/.index/b.pw.toml", "filename = 'b.jar\n[[[\n=\n[download]\nhash = '");
		write("mods/.index/Nom Bizarre.pw.toml", "filename = 'c.jar'\n[download]\nhash-format = 'sha1'\nhash = '" + SHA1 + "'\n[update.curseforge]\nfile-id = 4\nproject-id = 3\n");
		write("mods/.index/d.pw.toml", "filename = 'd.jar'\n[download]\nhash-format = 'sha1'\nhash = '" + SHA1 + "'\n[update.curseforge]\nfile-id = 99999999999\nproject-id = -3\n");
		// Une vieille empreinte que Portcraft ne calcule pas : rien ne prouve que le fichier est le bon.
		write("mods/.index/e.pw.toml", "filename = 'e.jar'\n[download]\nhash-format = 'murmur2'\nhash = '123'\n[update.curseforge]\nfile-id = 4\nproject-id = 3\n");
		assertEquals(new Origin(1, 2, "a"), of("a.jar", 5, SHA1));
		assertNull(of("b.jar", 5, SHA1));
		assertEquals(new Origin(3, 4, ""), of("c.jar", 5, SHA1));
		assertNull(of("d.jar", 5, SHA1));
		assertNull(of("e.jar", 5, SHA1));
	}

	@Test
	void leavesModrinthAlone() throws IOException {
		write("mods/.index/a.pw.toml", "filename = 'a.jar'\n[download]\nhash-format = 'sha512'\nhash = 'ff'\n[update.modrinth]\nmod-id = 'jtmvUHXj'\nversion = 'Fb55Fgjz'\n");
		assertNull(of("a.jar", 5, SHA1));
	}

	// ---- Application CurseForge ----

	private static String addon(String name, String more, String file) {
		return "{\"addonID\":360203,\"name\":\"Guard Villagers\",\"webSiteURL\":\"https://www.curseforge.com/minecraft/mc-mods/guard-villagers\",\"fileNameOnDisk\":\"" + name
				+ "\"" + more + ",\"installedFile\":{\"id\":8767509,\"fileName\":\"autre.jar\"" + file + "}}";
	}

	private void instance(String addons) throws IOException {
		write("minecraftinstance.json", "{\"gameVersion\":\"1.21.1\",\"baseModLoader\":{\"name\":\"neoforge-21.1.252\",\"list\":[1,{\"mods\":[]}]},\"installPath\":\"C:\\\\Users\\\\x\",\"installedAddons\":["
				+ addons + "],\"projectID\":0}");
	}

	@Test
	void readsTheCurseForgeApplication() throws IOException {
		instance(addon("g.jar", "", ",\"fileLength\":283407,\"hashes\":[{\"type\":2,\"value\":\"d1ce\"},{\"type\":1,\"value\":\"" + SHA1.toUpperCase() + "\"}]"));
		Origin origin = new Origin(360203, 8767509, "guard-villagers");
		assertEquals(origin, of("g.jar", 283407, SHA1));
		assertNull(of("g.jar", 283407, "0".repeat(40)));
		assertNull(of("autre.jar", 283407, SHA1));
	}

	/** Les anciens fichiers n'ont souvent pas d'empreinte. */
	@Test
	void fallsBackToTheSize() throws IOException {
		instance(addon("g.jar", "", ",\"fileLength\":283407,\"hashes\":[]") + "," + addon("h.jar", "", ""));
		assertEquals(360203, of("g.jar", 283407, SHA1).project());
		assertNull(of("g.jar", 283408, SHA1));
		assertNull(of("h.jar", 283407, SHA1));
	}

	@Test
	void readsOldCapitalLettersAndOddNames() throws IOException {
		instance("{\"addonID\":7,\"webSiteURL\":\"https://www.curseforge.com/minecraft/mc-mods/shrink_/\",\"FileNameOnDisk\":\"s.jar\","
				+ "\"installedFile\":{\"id\":8,\"Hashes\":[{\"type\":1,\"value\":\"" + SHA1 + "\"}]}},"
				+ "{\"addonID\":9,\"webSiteURL\":\"https://exemple.test/../a b\",\"installedFile\":{\"id\":10,\"fileName\":\"t.jar\",\"fileLength\":5}},"
				+ "{\"addonID\":\"onze\",\"installedFile\":null},null,3," + addon("g.jar", "", ",\"fileLength\":5"));
		assertEquals(new Origin(7, 8, "shrink_"), of("s.jar", 1, SHA1));
		assertEquals(new Origin(9, 10, ""), of("t.jar", 5, SHA1));
		assertEquals(360203, of("g.jar", 5, SHA1).project());
	}

	@Test
	void keepsWhatWasReadBeforeTheDamage() throws IOException {
		write("minecraftinstance.json", "{\"installedAddons\":[" + addon("g.jar", "", ",\"fileLength\":5") + ",{\"addonID\":");
		assertEquals(360203, of("g.jar", 5, SHA1).project());
	}

	// ---- ATLauncher et X Minecraft Launcher ----

	@Test
	void readsAtLauncher() throws IOException {
		String mods = "[{\"name\":\"A\",\"file\":\"a.jar\",\"disabled\":false,\"curseForgeProjectId\":11,\"curseForgeFileId\":12,\"curseForgeProject\":{\"id\":11,\"slug\":\"mod-a\"},"
				+ "\"curseForgeFile\":{\"id\":12,\"fileLength\":5,\"hashes\":[{\"value\":\"" + SHA1 + "\",\"algo\":1}]}},"
				+ "{\"file\":\"b.jar\",\"curseModId\":13,\"curseFileId\":14,\"curseMod\":{\"links\":{\"websiteUrl\":\"https://www.curseforge.com/minecraft/mc-mods/mod-b\"}},\"curseFile\":{\"fileLength\":6}},"
				+ "{\"file\":\"c.jar\",\"modrinthProject\":{\"id\":\"x\"}}]";
		write("instance.json", "{\"id\":\"1.21.1\",\"libraries\":[],\"launcher\":{\"name\":\"Pack\",\"mods\":" + mods + ",\"version\":\"1\"}}");
		assertEquals(new Origin(11, 12, "mod-a"), of("a.jar", 5, SHA1));
		assertEquals(new Origin(13, 14, "mod-b"), of("b.jar", 6, SHA1));
		assertNull(of("c.jar", 6, SHA1));
	}

	/** Même nom de fichier, autre contenu : ce lanceur ne dit rien de chaque mod. */
	@Test
	void ignoresOtherLaunchers() throws IOException {
		write("instance.json", "{\"runtime\":{\"minecraft\":\"1.21.1\"},\"upstream\":{\"type\":\"curseforge-modpack\",\"modId\":1,\"fileId\":2},\"launcher\":\"x\",\"mods\":3}");
		assertNull(of("a.jar", 5, SHA1));
	}
}
