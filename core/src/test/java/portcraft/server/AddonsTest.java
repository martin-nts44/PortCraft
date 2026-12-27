package portcraft.server;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import portcraft.server.Addons.Addon;

class AddonsTest {
	private static final String LUCKPERMS = "name: LuckPerms\nversion: 5.5.95\nauthor: Luck\nmain: me.lucko.Loader\n";

	@TempDir
	Path root;
	private Path plugins;
	private Path mods;
	private Path downloads;

	@BeforeEach
	void folders() throws IOException {
		plugins = Files.createDirectories(root.resolve("serveur/plugins"));
		mods = Files.createDirectories(root.resolve("serveur/mods"));
		downloads = Files.createDirectories(root.resolve("telechargements"));
	}

	/** Fabrique un .jar : un nom de fichier, puis son contenu, et ainsi de suite. */
	static Path jar(Path file, String... entries) throws IOException {
		Files.createDirectories(file.getParent());
		try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
			for (int i = 0; i < entries.length; i += 2) {
				zip.putNextEntry(new ZipEntry(entries[i]));
				zip.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();
			}
			if (entries.length == 0) zip.putNextEntry(new ZipEntry("vide.txt"));
		}
		return file;
	}

	private static void refuses(ServerException.Reason reason, org.junit.jupiter.api.function.Executable action) {
		assertEquals(reason, assertThrows(ServerException.class, action).reason());
	}

	private static List<String> names(Path folder) throws IOException {
		try (Stream<Path> files = Files.list(folder)) {
			return files.map(file -> file.getFileName().toString()).sorted().toList();
		}
	}

	@Test
	void listsPluginsByName() throws Exception {
		jar(plugins.resolve("lp.jar"), "plugin.yml", LUCKPERMS);
		jar(plugins.resolve("z.jar.disabled"), "plugin.yml", "name: chunky\nversion: '1.4' # la bonne\nauthors: [pop4959, \"Ana\"]\n");
		jar(plugins.resolve("p.JAR"), "paper-plugin.yml", "name: Papier\nversion: 2\nauthors:\n  - Léo\n- Mia\n", "plugin.yml", "name: Ancien\n");
		Files.writeString(plugins.resolve("notes.txt"), "rien");
		Files.createDirectories(plugins.resolve("LuckPerms.jar"));
		assertEquals(List.of(new Addon(plugins.resolve("z.jar.disabled"), "chunky", "chunky", "1.4", "pop4959, Ana", false),
				new Addon(plugins.resolve("lp.jar"), "LuckPerms", "LuckPerms", "5.5.95", "Luck", true),
				new Addon(plugins.resolve("p.JAR"), "Papier", "Papier", "2", "Léo, Mia", true)), Addons.list(plugins));
	}

	@Test
	void ignoresNestedKeysOfAPlugin() throws Exception {
		jar(plugins.resolve("a.jar"), "plugin.yml", "\ufeffcommands:\n  name: piege\n  x:\n    version: 9\ndescription: |\n  version: 8\nname: \"Vrai\"\r\nversion: ${project.version}\n");
		assertEquals(new Addon(plugins.resolve("a.jar"), "Vrai", "Vrai", "", "", true), Addons.list(plugins).getFirst());
	}

	@Test
	void listsEveryKindOfMod() throws Exception {
		jar(mods.resolve("1.jar"), "fabric.mod.json", """
				{"schemaVersion": 1, "id": "lithium", "name": "Lithium", "version": "0.15", "authors": ["Ana", {"name": "Bob", "contact": {}}, 3]}""");
		jar(mods.resolve("2.jar"), "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nImplementation-Version: 21.1\r\n .7\r\n\r\nName: x\r\nImplementation-Version: 9\r\n",
				"META-INF/neoforge.mods.toml", """
						modLoader="javafml" #obligatoire
						[[dependencies.a]]
						modId="piege"
						[[mods]] # le premier
						modId="create"
						description='''
						version="piege"
						'''
						version="${file.jarVersion}"
						displayName = "Create"
						authors=["simi", "autres"]
						[[mods]]
						modId="second"
						""");
		jar(mods.resolve("3.jar"), "META-INF/mods.toml", "[[mods]]\nmodId='jei'\nversion='''19.1'''\n");
		jar(mods.resolve("4.jar"), "quilt.mod.json",
				"{\"quilt_loader\": {\"id\": \"q\", \"version\": \"1\", \"metadata\": {\"name\": \"Quille\", \"contributors\": {\"Zoé\": \"Owner\"}}}}");
		assertEquals(List.of(new Addon(mods.resolve("2.jar"), "create", "Create", "21.1.7", "simi, autres", true),
				new Addon(mods.resolve("3.jar"), "jei", "jei", "19.1", "", true),
				new Addon(mods.resolve("1.jar"), "lithium", "Lithium", "0.15", "Ana, Bob, 3", true),
				new Addon(mods.resolve("4.jar"), "q", "Quille", "1", "Zoé", true)), Addons.list(mods));
	}

	@Test
	void keepsUnreadableFilesInTheList() throws Exception {
		Files.writeString(mods.resolve("abime.jar"), "PK mais pas vraiment une archive");
		Files.write(mods.resolve("vide.jar"), new byte[0]);
		jar(mods.resolve("json.jar"), "fabric.mod.json", "{\"id\": ");
		jar(mods.resolve("tableau.jar"), "fabric.mod.json", "[]");
		jar(mods.resolve("quille.jar"), "quilt.mod.json", "{}");
		List<Addon> all = Addons.list(mods);
		assertEquals(List.of("abime", "json", "quille", "tableau", "vide"), all.stream().map(Addon::name).toList());
		assertEquals(List.of("abime", "json", "quille", "tableau", "vide"), all.stream().map(Addon::id).toList());
	}

	@Test
	void cleansTextsFromStrangers() throws Exception {
		jar(plugins.resolve("a.jar"), "plugin.yml", "name: §4§lRouge\u0007\u202e vif\nversion: " + "9".repeat(5_000) + "\nauthors: [" + "a, ".repeat(50_000) + "]\n");
		Addon addon = Addons.list(plugins).getFirst();
		assertEquals("Rouge vif", addon.name());
		assertEquals(64, addon.version().length());
		assertTrue(addon.author().length() <= 64);
	}

	@Test
	void missingFolderIsEmpty() throws Exception {
		assertEquals(List.of(), Addons.list(root.resolve("absent")));
	}

	@Test
	void addsOnlyWhatTheFolderCanLoad() throws Exception {
		Path plugin = jar(downloads.resolve("LuckPerms.jar"), "plugin.yml", LUCKPERMS);
		Path mod = jar(downloads.resolve("lithium.jar"), "fabric.mod.json", "{\"id\": \"lithium\"}");
		Path both = jar(downloads.resolve("via.jar"), "plugin.yml", "name: ViaVersion\n", "fabric.mod.json", "{\"id\": \"viaversion\"}");
		Path library = jar(downloads.resolve("kotlin.jar"), "META-INF/MANIFEST.MF", "FMLModType: LIBRARY\n");
		assertEquals("LuckPerms", Addons.add(plugin, plugins, true).name());
		assertEquals("lithium", Addons.add(mod, mods, false).id());
		assertEquals("ViaVersion", Addons.add(both, plugins, true).id());
		assertEquals("viaversion", Addons.add(both, mods, false).id());
		assertEquals("kotlin", Addons.add(library, mods, false).id());
		assertTrue(Files.exists(plugin));

		refuses(ServerException.Reason.OTHER_JAR, () -> Addons.add(mod, plugins, true));
		refuses(ServerException.Reason.OTHER_JAR, () -> Addons.add(plugin, mods, false));
		Path neither = jar(downloads.resolve("rien.jar"), "a.txt", "a");
		Path proxy = jar(downloads.resolve("proxy.jar"), "velocity-plugin.json", "{}");
		Path text = Files.writeString(downloads.resolve("texte.jar"), "bonjour");
		Path zip = jar(downloads.resolve("LuckPerms.zip"), "plugin.yml", LUCKPERMS);
		for (Path file : List.of(neither, proxy, text, zip)) {
			refuses(ServerException.Reason.OTHER_JAR, () -> Addons.add(file, plugins, true));
			refuses(ServerException.Reason.OTHER_JAR, () -> Addons.add(file, mods, false));
		}
		Path cut = downloads.resolve("coupe.jar");
		Files.write(cut, java.util.Arrays.copyOf(Files.readAllBytes(plugin), 60));
		refuses(ServerException.Reason.FILES, () -> Addons.add(cut, plugins, true));
		refuses(ServerException.Reason.FILES, () -> Addons.add(downloads.resolve("absent.jar"), plugins, true));
		assertEquals(List.of("LuckPerms.jar", "via.jar"), names(plugins));
		assertEquals(List.of("kotlin.jar", "lithium.jar", "via.jar"), names(mods));
	}

	@Test
	void addsIntoAFolderThatDoesNotExistYet() throws Exception {
		Path plugin = jar(downloads.resolve("Lp.JAR"), "plugin.yml", LUCKPERMS);
		Path folder = root.resolve("neuf/plugins");
		assertEquals(folder.resolve("Lp.jar"), Addons.add(plugin, folder, true).file());
	}

	@Test
	void replacingKeepsTheOldFileInTheBin() throws Exception {
		Path file = jar(downloads.resolve("lp.jar"), "plugin.yml", LUCKPERMS);
		Addons.add(file, plugins, true);
		jar(file, "plugin.yml", LUCKPERMS.replace("5.5.95", "5.5.98"));
		Addon added = Addons.add(file, plugins, true);
		assertEquals("5.5.98", added.version());
		assertEquals(List.of("lp.jar"), names(plugins));
		assertEquals(List.of("lp.jar"), names(root.resolve("serveur/portcraft-corbeille")));
		assertEquals(added, Addons.add(added.file(), plugins, true));
		assertEquals(List.of("lp.jar"), names(root.resolve("serveur/portcraft-corbeille")));
	}

	@Test
	void turnsOffAndOn() throws Exception {
		jar(plugins.resolve("lp.jar"), "plugin.yml", LUCKPERMS);
		Addon on = Addons.list(plugins).getFirst();
		Addons.enable(on, true);
		Addons.enable(on, false);
		Addon off = Addons.list(plugins).getFirst();
		assertFalse(off.enabled());
		assertEquals("lp.jar.disabled", off.file().getFileName().toString());
		refuses(ServerException.Reason.FILES, () -> Addons.enable(on, false));
		jar(plugins.resolve("lp.jar"), "plugin.yml", LUCKPERMS);
		refuses(ServerException.Reason.FILES, () -> Addons.enable(off, true));
		Files.delete(plugins.resolve("lp.jar"));
		Addons.enable(off, true);
		assertEquals(on, Addons.list(plugins).getFirst());
	}

	@Test
	void removingNeverOverwritesTheBin() throws Exception {
		for (int i = 0; i < 3; i++) {
			jar(plugins.resolve("lp.jar"), "plugin.yml", LUCKPERMS + "n: " + i);
			Addons.remove(Addons.list(plugins).getFirst());
		}
		jar(plugins.resolve("lp.jar.disabled"), "plugin.yml", LUCKPERMS);
		Addon last = Addons.list(plugins).getFirst();
		Addons.remove(last);
		assertEquals(List.of(), names(plugins));
		assertEquals(List.of("lp (2).jar", "lp (3).jar", "lp.jar", "lp.jar.disabled"), names(root.resolve("serveur/portcraft-corbeille")));
		refuses(ServerException.Reason.FILES, () -> Addons.remove(last));
	}

	/** Ce que fait un serveur en marche avec ses .jar. */
	@Test
	@EnabledOnOs(OS.WINDOWS)
	void aFileInUseIsExplained() throws Exception {
		Path file = jar(plugins.resolve("lp.jar"), "plugin.yml", LUCKPERMS);
		Path newer = jar(downloads.resolve("lp.jar"), "plugin.yml", LUCKPERMS);
		Addon addon = Addons.list(plugins).getFirst();
		try (RandomAccessFile open = new RandomAccessFile(file.toFile(), "r")) {
			refuses(ServerException.Reason.FILES, () -> Addons.remove(addon));
			refuses(ServerException.Reason.FILES, () -> Addons.enable(addon, false));
			refuses(ServerException.Reason.FILES, () -> Addons.add(newer, plugins, true));
			assertTrue(assertThrows(ServerException.class, () -> Addons.remove(addon)).getMessage().contains("arrête-le"));
		}
		assertEquals(List.of("lp.jar"), names(plugins));
		Addons.remove(addon);
	}
}
