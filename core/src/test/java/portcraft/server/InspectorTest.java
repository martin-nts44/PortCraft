package portcraft.server;

import static org.junit.jupiter.api.Assertions.*;
import static portcraft.server.AddonsTest.jar;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InspectorTest {
	private static final String ARGS = System.getProperty("os.name").startsWith("Windows") ? "win_args.txt" : "unix_args.txt";
	private static final String NEOFORGE = "libraries/net/neoforged/neoforge/";

	@TempDir
	Path root;
	private Path server;

	@BeforeEach
	void folder() throws IOException {
		server = Files.createDirectories(root.resolve("mon serveur"));
	}

	private static String main(String name) {
		return "Manifest-Version: 1.0\r\nMain-Class: " + name + "\r\n\r\n";
	}

	private static String version(String id) {
		return "{\"id\": \"" + id + "\", \"name\": \"x\"}";
	}

	private Path vanilla(String name, String version) throws IOException {
		return jar(server.resolve(name), "META-INF/MANIFEST.MF", main("net.minecraft.bundler.Main"), "version.json", version(version), "META-INF/main-class",
				"net.minecraft.server.Main", "META-INF/versions.list", "ab12\t" + version + "\t" + version + "/server-" + version + ".jar");
	}

	private Path paper(String name, String project, String version) throws IOException {
		return jar(server.resolve(name), "META-INF/MANIFEST.MF", main("io.papermc.paperclip.Main"), "version.json", version(version), "META-INF/main-class",
				"org.bukkit.craftbukkit.Main", "META-INF/download-context", "x", "META-INF/versions.list",
				"ab12\t" + version + "\t" + version + "/" + project + "-" + version + ".jar");
	}

	private Path plain(String name, String main) throws IOException {
		return jar(server.resolve(name), "META-INF/MANIFEST.MF", main(main));
	}

	private void text(String name, String content) throws IOException {
		Path file = server.resolve(name);
		Files.createDirectories(file.getParent());
		Files.writeString(file, content);
	}

	private void neoForge(String version, String game) throws IOException {
		String arguments = "-DlibraryDirectory=libraries\n--launchTarget forgeserver\n--fml.neoForgeVersion " + version + (game == null ? "" : "\n--fml.mcVersion " + game);
		text(NEOFORGE + version + "/win_args.txt", arguments);
		text(NEOFORGE + version + "/unix_args.txt", arguments);
	}

	private void runScripts(String version) throws IOException {
		text("run.bat", "@echo off\r\nREM java -jar piege.jar\r\njava @user_jvm_args.txt @" + NEOFORGE + version + "/win_args.txt %*\r\npause\r\n");
		text("run.sh", "#!/usr/bin/env sh\n# java -jar piege.jar\nexec java @user_jvm_args.txt @" + NEOFORGE + version + "/unix_args.txt \"$@\"\n");
	}

	private void found(Path choice, ServerKind kind, String brand, String version, String... program) throws ServerException {
		assertEquals(new Found(server, new Launch(List.of(), List.of(program)), kind, brand, version), Inspector.inspect(choice));
	}

	private void refuses(ServerException.Reason reason, Path choice) {
		assertEquals(reason, assertThrows(ServerException.class, () -> Inspector.inspect(choice)).reason());
	}

	@Test
	void vanilla() throws Exception {
		Path jar = vanilla("server.jar", "26.4.1");
		found(jar, ServerKind.VANILLA, "Vanilla", "26.4.1", "-jar", "server.jar");
		found(server, ServerKind.VANILLA, "Vanilla", "26.4.1", "-jar", "server.jar");
		found(jar(server.resolve("vieux.jar"), "META-INF/MANIFEST.MF", main("net.minecraft.server.MinecraftServer"), "joptsimple/OptionParser.class", "",
				"version.json", version("1.14.4 / f0d1d9")), ServerKind.VANILLA, "Vanilla", "1.14.4", "-jar", "vieux.jar");
	}

	@Test
	void paperAndItsForksEvenRenamed() throws Exception {
		found(paper("server.jar", "paper", "1.21.1"), ServerKind.PLUGINS, "Paper", "1.21.1", "-jar", "server.jar");
		found(paper("paper.jar", "purpur", "1.21.4"), ServerKind.PLUGINS, "Purpur", "1.21.4", "-jar", "paper.jar");
		found(paper("a.jar", "folia", "26.3"), ServerKind.PLUGINS, "Folia", "26.3", "-jar", "a.jar");
		found(paper("pufferfish-inconnu.jar", "server", "1.21"), ServerKind.PLUGINS, "Pufferfish", "1.21", "-jar", "pufferfish-inconnu.jar");
		found(jar(server.resolve("leaf.jar"), "META-INF/MANIFEST.MF", main("cn.dreeam.leaper.Main"), "META-INF/download-context", "x", "META-INF/versions.list",
				"ab\t1.21.11\t1.21.11/leaf-1.21.11.jar"), ServerKind.PLUGINS, "Leaf", "1.21.11", "-jar", "leaf.jar");
		found(jar(server.resolve("vieux.jar"), "META-INF/MANIFEST.MF", main("io.papermc.paperclip.Paperclip"), "patch.properties", "version=1.16.5\n"),
				ServerKind.PLUGINS, "Paper", "1.16.5", "-jar", "vieux.jar");
	}

	@Test
	void spigot() throws Exception {
		found(jar(server.resolve("server.jar"), "META-INF/MANIFEST.MF", main("org.bukkit.craftbukkit.bootstrap.Main"), "META-INF/versions.list",
				"ab\tspigot-1.21.1-R0.1-SNAPSHOT\tspigot-1.21.1-R0.1-SNAPSHOT.jar"), ServerKind.PLUGINS, "Spigot", "1.21.1", "-jar", "server.jar");
	}

	@Test
	void fabricLauncher() throws Exception {
		Path jar = jar(server.resolve("fabric.jar"), "META-INF/MANIFEST.MF", main("net.fabricmc.installer.ServerLauncher"), "install.properties",
				"fabric-loader-version=0.19.3\ngame-version=26.4.1");
		found(jar, ServerKind.MODS, "Fabric", "26.4.1", "-jar", "fabric.jar");
		vanilla(".fabric/server/26.4.1-server.jar", "26.4.1");
		found(server.resolve(".fabric/server/26.4.1-server.jar"), ServerKind.MODS, "Fabric", "26.4.1", "-jar", "fabric.jar");
	}

	/** Ouvrir le monde avec le server.jar de Mojang, posé à côté, effacerait tout ce que les mods y ont ajouté. */
	@Test
	void installedFabricHidesTheGameJar() throws Exception {
		plain("fabric-server-launch.jar", "net.fabricmc.loader.impl.launch.server.FabricServerLauncher");
		vanilla("server.jar", "1.21.1");
		for (Path choice : List.of(server, server.resolve("fabric-server-launch.jar"), server.resolve("server.jar"))) {
			found(choice, ServerKind.MODS, "Fabric", "1.21.1", "-jar", "fabric-server-launch.jar");
		}
		Files.move(server.resolve("server.jar"), server.resolve("jeu.jar"));
		text("fabric-server-launcher.properties", "#Fri Jan 01\nserverJar=jeu.jar\n");
		found(server, ServerKind.MODS, "Fabric", "1.21.1", "-jar", "fabric-server-launch.jar");
		Files.delete(server.resolve("fabric-server-launch.jar"));
		found(server, ServerKind.VANILLA, "Vanilla", "1.21.1", "-jar", "jeu.jar");
	}

	@Test
	void fabricVersionFromItsMappings() throws Exception {
		jar(server.resolve("fabric-server-launch.jar"), "META-INF/MANIFEST.MF",
				"Main-Class: net.fabricmc.loader.impl.launch.server.FabricServerLauncher\r\nClass-Path: libraries/a.jar libraries/net/fabricmc/interme\r\n diary/1.21.4/intermediary-1.21.4.jar\r\n");
		text("fabric-server-launcher.properties", "serverJar=../../ailleurs.jar");
		found(server, ServerKind.MODS, "Fabric", "1.21.4", "-jar", "fabric-server-launch.jar");
	}

	@Test
	void quilt() throws Exception {
		plain("quilt-server-launch.jar", "org.quiltmc.loader.impl.launch.server.QuiltServerLauncher");
		vanilla("server.jar", "1.21.1");
		found(server, ServerKind.MODS, "Quilt", "1.21.1", "-jar", "quilt-server-launch.jar");
	}

	@Test
	void neoForge() throws Exception {
		neoForge("21.1.255", "1.21.1");
		runScripts("21.1.255");
		plain("server.jar", "net.neoforged.serverstarterjar.Main8");
		plain("neoforge-21.1.255-installer.jar", "net.minecraftforge.installer.SimpleInstaller");
		String program = "@" + NEOFORGE + "21.1.255/" + ARGS;
		found(server, ServerKind.MODS, "NeoForge", "1.21.1", program);
		text("user_jvm_args.txt", "# -Xmx4G");
		Found expected = new Found(server, new Launch(List.of("@user_jvm_args.txt"), List.of(program)), ServerKind.MODS, "NeoForge", "1.21.1");
		for (String choice : List.of("", "run.bat", "run.sh", "server.jar", "libraries")) assertEquals(expected, Inspector.inspect(server.resolve(choice)));
		refuses(ServerException.Reason.INSTALLER, server.resolve("neoforge-21.1.255-installer.jar"));
	}

	@Test
	void severalNeoForgeVersions() throws Exception {
		neoForge("21.1.99", null);
		neoForge("21.1.255", null);
		found(server, ServerKind.MODS, "NeoForge", "1.21.1", "@" + NEOFORGE + "21.1.255/" + ARGS);
		runScripts("21.1.99");
		found(server, ServerKind.MODS, "NeoForge", "1.21.1", "@" + NEOFORGE + "21.1.99/" + ARGS);
	}

	@Test
	void neoForgeNumbers() {
		Map<String, String> expected = Map.of("21.1.255", "1.21.1", "21.0.10-beta", "1.21", "20.6.1", "1.20.6", "21.11.42", "1.21.11", "26.1.0.19-beta", "26.1",
				"26.4.1.5-beta", "26.4.1", "26.2.0.95", "26.2");
		expected.forEach((version, game) -> assertEquals(game, Inspector.neoForgeGame(version)));
		for (String odd : List.of("", "abc", "21", "0.25w14craftmine.3-beta")) assertNull(Inspector.neoForgeGame(odd));
	}

	@Test
	void forge() throws Exception {
		String place = "libraries/net/minecraftforge/forge/1.21.1-52.1.0/";
		text(place + ARGS, "-jar forge-1.21.1-52.1.0-shim.jar");
		plain("forge-1.21.1-52.1.0-shim.jar", "net.minecraftforge.bootstrap.shim.Main");
		text("run.bat", "java -jar forge-1.21.1-52.1.0-shim.jar --onlyCheckJava\r\njava @user_jvm_args.txt @" + place + "win_args.txt %*\r\n");
		for (String choice : List.of("", "run.bat", "forge-1.21.1-52.1.0-shim.jar")) {
			found(server.resolve(choice), ServerKind.MODS, "Forge", "1.21.1", "@" + place + ARGS);
		}
	}

	@Test
	void oldForge() throws Exception {
		plain("forge-1.16.5-36.2.39.jar", "net.minecraftforge.server.ServerMain");
		vanilla("minecraft_server.1.16.5.jar", "1.16.5");
		found(server, ServerKind.MODS, "Forge", "1.16.5", "-jar", "forge-1.16.5-36.2.39.jar");
	}

	@Test
	void hybrids() throws Exception {
		Map<String, String> brands = Map.of("io.izzel.arclight.server.Launcher", "Arclight", "com.mohistmc.launcher.youer.Main", "Youer", "com.mohistmc.MohistMCStart",
				"Mohist", "com.mohistmc.banner.BannerLauncher", "Banner", "com.mohistmc.launcher.silkard.SilkardLauncher", "Silkard", "com.taiyitistmc.TaiyitistLauncher",
				"Taiyitist", "org.kettingpowered.launcher.Main", "Ketting", "org.magmafoundation.magma.MagmaStart", "Magma",
				"org.teneted.neotenet.launcher.NeoTenetLauncher", "NeoTenet");
		for (Map.Entry<String, String> known : brands.entrySet()) {
			// Certains embarquent un installateur de NeoForge, ou une fiche de mod.
			Path jar = jar(server.resolve("server.jar"), "META-INF/MANIFEST.MF",
					"Main-Class: " + known.getKey() + "\r\nImplementation-Version: hybride-1.21.1-1.0.2-SNAPSHOT-a3e2991\r\n", "install_profile.json", "{}",
					"version.json", version("neoforge-21.1.268"), "fabric.mod.json", "{}");
			found(jar, ServerKind.HYBRID, known.getValue(), "1.21.1", "-jar", "server.jar");
		}
	}

	/** Arclight fait installer NeoForge dans le même dossier, run.bat compris. */
	@Test
	void aHybridIsNotTheNeoForgeItInstalled() throws Exception {
		plain("arclight-neoforge-1.21.1-1.0.2.jar", "io.izzel.arclight.server.Launcher");
		neoForge("21.1.264", "1.21.1");
		runScripts("21.1.264");
		for (String choice : List.of("", "run.bat", "libraries")) {
			found(server.resolve(choice), ServerKind.HYBRID, "Arclight", "1.21.1", "-jar", "arclight-neoforge-1.21.1-1.0.2.jar");
		}
	}

	@Test
	void fabricWithCardboardIsAHybrid() throws Exception {
		jar(server.resolve("fabric.jar"), "META-INF/MANIFEST.MF", main("net.fabricmc.installer.ServerLauncher"), "install.properties", "game-version=1.21.11");
		Path mod = jar(server.resolve("mods/cb.jar"), "fabric.mod.json", "{\"id\": \"cardboard\", \"name\": \"Cardboard\"}");
		found(server, ServerKind.HYBRID, "Cardboard", "1.21.11", "-jar", "fabric.jar");
		Files.move(mod, server.resolve("mods/cb.jar.disabled"));
		found(server, ServerKind.MODS, "Fabric", "1.21.11", "-jar", "fabric.jar");
	}

	@Test
	void refusesWhatIsNotAServer() throws Exception {
		refuses(ServerException.Reason.PROXY, plain("velocity.jar", "com.velocitypowered.proxy.Velocity"));
		refuses(ServerException.Reason.PROXY, plain("server.jar", "net.md_5.bungee.Bootstrap"));
		refuses(ServerException.Reason.PROXY, server);
		refuses(ServerException.Reason.INSTALLER, plain("a.jar", "net.minecraftforge.installer.SimpleInstaller"));
		refuses(ServerException.Reason.INSTALLER, plain("b.jar", "net.fabricmc.installer.Main"));
		refuses(ServerException.Reason.INSTALLER, plain("c.jar", "net.neoforged.serverstarterjar.Main8"));
		refuses(ServerException.Reason.INSTALLER, server);
		refuses(ServerException.Reason.OTHER_JAR, jar(server.resolve("client.jar"), "META-INF/MANIFEST.MF", main("net.minecraft.client.Main"), "version.json",
				version("1.21.1"), "net/minecraft/client/main/Main.class", "", "net/minecraft/server/Main.class", ""));
		refuses(ServerException.Reason.OTHER_JAR, jar(server.resolve("fabric-loader.jar"), "META-INF/MANIFEST.MF",
				main("net.fabricmc.loader.impl.launch.server.FabricServerLauncher"), "fabric.mod.json", "{\"id\": \"fabricloader\"}"));
		refuses(ServerException.Reason.OTHER_JAR, jar(server.resolve("paper.jar"), "plugin.yml", "name: Faux\n"));
		refuses(ServerException.Reason.OTHER_JAR, jar(server.resolve("mod.jar"), "META-INF/neoforge.mods.toml", ""));
		refuses(ServerException.Reason.NOT_A_SERVER, plain("outil.jar", "org.example.Main"));
		refuses(ServerException.Reason.NOT_A_SERVER, jar(server.resolve("rien.jar")));
		refuses(ServerException.Reason.NOT_A_SERVER, plain("server-1.21.1.jar", "net.minecraft.server.Main"));
		refuses(ServerException.Reason.NOT_A_SERVER, Files.writeString(server.resolve("eula.txt"), "eula=false"));
		refuses(ServerException.Reason.NOT_A_SERVER, Files.createDirectories(root.resolve("vide")));
		refuses(ServerException.Reason.FILES, root.resolve("absent.jar"));
	}

	@Test
	void damagedAndTrappedJars() throws Exception {
		Path whole = paper("server.jar", "paper", "1.21.1");
		byte[] content = Files.readAllBytes(whole);
		refuses(ServerException.Reason.FILES, Files.write(whole, java.util.Arrays.copyOf(content, content.length - 30)));
		refuses(ServerException.Reason.FILES, server);
		refuses(ServerException.Reason.NOT_A_SERVER, Files.write(whole, new byte[0]));
		refuses(ServerException.Reason.NOT_A_SERVER, Files.writeString(whole, "<html>Page introuvable</html>"));
		// Une table des matières annoncée à 2 Go.
		byte[] trapped = content.clone();
		ByteBuffer.wrap(trapped).order(ByteOrder.LITTLE_ENDIAN).putInt(trapped.length - 10, Integer.MAX_VALUE);
		refuses(ServerException.Reason.FILES, Files.write(whole, trapped));
	}

	@Test
	void readsOnlyTheStartOfAGiantEntry() throws Exception {
		Path file = server.resolve("paper-1.21.1-133.jar");
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
			zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
			zip.write(main("io.papermc.paperclip.Main").getBytes());
			zip.write(new byte[40_000_000]);
			zip.putNextEntry(new ZipEntry("META-INF/download-context"));
			zip.putNextEntry(new ZipEntry("version.json"));
			zip.write("[".repeat(3_000_000).getBytes());
		}
		found(file, ServerKind.PLUGINS, "Paper", "1.21.1", "-jar", "paper-1.21.1-133.jar");
	}

	@Test
	void aScriptPicksAmongSeveralServers() throws Exception {
		paper("paper-1.21.1-130.jar", "paper", "1.21.1");
		paper("paper-1.21.1-133.jar", "paper", "1.21.1");
		refuses(ServerException.Reason.SEVERAL_SERVERS, server);
		for (String script : List.of("@echo off\r\n:: java -jar paper-1.21.1-130.jar\r\nset \"JAR=paper-1.21.1-133\"\r\njava -Xmx4G ^\r\n -jar \"%~dp0%JAR%.jar\" nogui\r\npause",
				"echo java -jar paper-1.21.1-130.jar\n\"C:\\Program Files\\Java\\bin\\java.exe\" -Xmx4G -jar .\\paper-1.21.1-133.jar --nogui",
				"#!/bin/bash\nSERVER=\"paper-1.21.1-133.jar\"\nwhile true; do java -Xms1G \\\n  -jar \"./${SERVER}\" nogui; done")) {
			text("start.bat", script);
			found(server, ServerKind.PLUGINS, "Paper", "1.21.1", "-jar", "paper-1.21.1-133.jar");
			found(server.resolve("start.bat"), ServerKind.PLUGINS, "Paper", "1.21.1", "-jar", "paper-1.21.1-133.jar");
		}
		text("autre.sh", "java -jar paper-1.21.1-130.jar");
		refuses(ServerException.Reason.SEVERAL_SERVERS, server);
		found(server.resolve("autre.sh"), ServerKind.PLUGINS, "Paper", "1.21.1", "-jar", "paper-1.21.1-130.jar");
	}

	@Test
	void aScriptCannotLeadOutOfTheFolder() throws Exception {
		jar(root.resolve("dehors.jar"), "META-INF/MANIFEST.MF", main("net.minecraft.bundler.Main"));
		for (String target : List.of("..\\dehors.jar", root.resolve("dehors.jar").toString(), "\\\\192.0.2.1\\partage\\x.jar", "a\u0000b.jar", "<>|?.jar", "")) {
			text("start.bat", "java -jar \"" + target + "\"");
			refuses(ServerException.Reason.NOT_A_SERVER, server.resolve("start.bat"));
		}
		StringBuilder doubling = new StringBuilder("set A=aaaaaaaaaaaaaaaa\r\n");
		for (int i = 0; i < 60; i++) doubling.append("set A=%A%%A%\r\n");
		text("start.bat", doubling + "java -jar %A%.jar");
		refuses(ServerException.Reason.NOT_A_SERVER, server.resolve("start.bat"));
	}

	@Test
	void aScriptMayLaunchFromASubfolder() throws Exception {
		paper("bin/paper.jar", "paper", "1.21.1");
		text("start.sh", "java -jar bin/paper.jar");
		found(server.resolve("start.sh"), ServerKind.PLUGINS, "Paper", "1.21.1", "-jar", "bin/paper.jar");
	}

	@Test
	void goesUpFromAnObviousSubfolder() throws Exception {
		paper("paper.jar", "paper", "1.21.1");
		jar(server.resolve("plugins/lp.jar"), "plugin.yml", "name: LuckPerms\n");
		text("Royaume/level.dat", "");
		vanilla("cache/mojang_1.21.1.jar", "1.21.1");
		jar(server.resolve("versions/1.21.1/paper-1.21.1.jar"), "META-INF/MANIFEST.MF", main("org.bukkit.craftbukkit.Main"));
		for (String choice : List.of("plugins", "Royaume", "cache", "versions", "versions/1.21.1/paper-1.21.1.jar", "cache/mojang_1.21.1.jar")) {
			found(server.resolve(choice), ServerKind.PLUGINS, "Paper", "1.21.1", "-jar", "paper.jar");
		}
		refuses(ServerException.Reason.OTHER_JAR, server.resolve("plugins/lp.jar"));
		refuses(ServerException.Reason.NOT_A_SERVER, Files.createDirectories(server.resolve("photos")));
	}

	@Test
	void versionFromPastRuns() throws Exception {
		Path jar = plain("server.jar", "org.bukkit.craftbukkit.bootstrap.Main");
		found(jar, ServerKind.PLUGINS, "Spigot", null, "-jar", "server.jar");
		text("versions/1.21.3/x.txt", "");
		found(jar, ServerKind.PLUGINS, "Spigot", "1.21.3", "-jar", "server.jar");
		text("version_history.json", "{\"currentVersion\": \"1.21.4-232-ver/1.21.4@12d8fe0 (MC: 1.21.4)\"}");
		found(jar, ServerKind.PLUGINS, "Spigot", "1.21.4", "-jar", "server.jar");
		text("logs/latest.log", "[12:00:00] [Server thread/INFO]: Starting minecraft server version 26.4-rc-2\n");
		found(jar, ServerKind.PLUGINS, "Spigot", "26.4-rc-2", "-jar", "server.jar");
	}

	@Test
	void tellsAServerFolderFromAnyOther() throws Exception {
		paper("paper.jar", "paper", "1.21.1");
		text("photo.png", "x");
		text("Carte/level.dat", "x");
		assertFalse(Inspector.looksInstalled(server), "Téléchargements");
		for (String trace : List.of("server.properties", "eula.txt", "libraries/a.jar", "versions/1.21.1/paper.jar", "world/level.dat")) {
			server = Files.createDirectories(root.resolve(trace.replaceAll("\\W", "")));
			text(trace, "x");
			assertTrue(Inspector.looksInstalled(server), trace);
		}
	}

	@Test
	void theGameFolderIsNotAServer() throws Exception {
		text("versions/1.21.1/1.21.1.jar", "x");
		text("libraries/a.jar", "x");
		text("options.txt", "x");
		assertFalse(Inspector.looksInstalled(server));
		text("server.properties", "x");
		assertTrue(Inspector.looksInstalled(server));
	}

	@Test
	void changesNothing() throws Exception {
		neoForge("21.1.255", "1.21.1");
		runScripts("21.1.255");
		paper("paper.jar", "paper", "1.21.1");
		List<Path> before = everything();
		assertEquals("NeoForge", Inspector.inspect(root.resolve("mon serveur/../mon serveur/./plugins/..")).brand());
		assertEquals(before, everything());
	}

	private List<Path> everything() throws IOException {
		try (Stream<Path> files = Files.walk(root)) {
			return files.sorted().toList();
		}
	}
}
