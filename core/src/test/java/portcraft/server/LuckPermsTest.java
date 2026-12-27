package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import portcraft.server.Modrinth.Installed;
import portcraft.server.ModrinthTest.Site;
import portcraft.server.ServerException.Reason;

@ResourceLock("modrinth")
class LuckPermsTest {
	private static final String DATE = "2026-01-01T00:00:00Z";
	private static final UUID PLAYER = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");

	@TempDir
	Path directory;

	private SavedServer server(ServerKind kind, String brand, String gameVersion) {
		return new SavedServer("id", "Serveur", directory, Launch.jar("server.jar"), kind, brand, gameVersion, 2048, true);
	}

	@Test
	void knowsWhereItExists() {
		for (String version : Modrinth.VERSIONS) {
			assertTrue(LuckPerms.available(ServerKind.PLUGINS, "Paper", version), version);
			assertTrue(LuckPerms.available(ServerKind.HYBRID, "Arclight", version), version);
			assertFalse(LuckPerms.available(ServerKind.VANILLA, "Vanilla", version), version);
			for (String brand : List.of("Fabric", "NeoForge")) assertEquals(!version.equals("1.21.2"), LuckPerms.available(ServerKind.MODS, brand, version), version);
		}
		assertFalse(LuckPerms.available(ServerKind.MODS, "Forge", "1.21.1"));
		assertFalse(LuckPerms.available(ServerKind.PLUGINS, "Paper", null));
		assertFalse(LuckPerms.available(ServerKind.PLUGINS, "Paper", "27.1"));
	}

	@Test
	void recognisesItWhateverTheFileName() throws Exception {
		SavedServer paper = server(ServerKind.PLUGINS, "Paper", "1.21.1");
		SavedServer neoForge = server(ServerKind.MODS, "NeoForge", "1.21.1");
		SavedServer hybrid = server(ServerKind.HYBRID, "Arclight", "1.21.1");
		assertFalse(LuckPerms.installed(paper), "aucun dossier");
		Files.createDirectories(paper.plugins());
		Files.createDirectories(paper.mods());
		Files.write(paper.plugins().resolve("LuckPerms.jar"), ModrinthTest.plugin("Autre", "1"));
		Files.write(paper.plugins().resolve("off.jar.disabled"), ModrinthTest.plugin("LuckPerms", "1"));
		assertFalse(LuckPerms.installed(paper));
		Files.write(paper.mods().resolve("droits.jar"), ModrinthTest.jar("META-INF/neoforge.mods.toml", "[[mods]]\nmodId=\"luckperms\"\n"));
		assertTrue(LuckPerms.installed(neoForge));
		assertTrue(LuckPerms.installed(hybrid));
		assertFalse(LuckPerms.installed(paper), "un serveur à plugins ne charge pas les mods");
		Files.write(paper.plugins().resolve("droits.jar"), ModrinthTest.plugin("LuckPerms", "5"));
		assertTrue(LuckPerms.installed(paper));
	}

	@Test
	void installsTheRightFile() throws Exception {
		try (Site site = new Site()) {
			site.publish(LuckPerms.PROJECT, "LuckPerms-Bukkit.jar", ModrinthTest.plugin("LuckPerms", "5"), "release", DATE, List.of("bukkit", "paper", "spigot"),
					List.of("1.21.1", "26.4"));
			site.publish(LuckPerms.PROJECT, "LuckPerms-Fabric.jar", ModrinthTest.jar("fabric.mod.json",
					"{\"id\":\"luckperms\",\"environment\":\"server\",\"depends\":{\"fabricloader\":\">=0.9.0\",\"fabric-api-base\":\"*\",\"fabric-command-api-v2\":\"*\"}}"),
					"release", DATE, List.of("fabric"), List.of("1.21.1"));
			site.publish("P7dR8mSH", "fabric-api.jar", ModrinthTest.jar("fabric.mod.json", "{\"id\":\"fabric-api\"}"), "release", DATE, List.of("fabric"),
					List.of("1.21.1"));

			SavedServer hybrid = server(ServerKind.HYBRID, "Arclight", "1.21.1");
			LuckPerms.install(hybrid, new Progress());
			assertEquals(List.of("LuckPerms-Bukkit.jar"), ModrinthTest.names(hybrid.plugins()));
			assertFalse(Files.exists(hybrid.mods()));

			SavedServer fabric = server(ServerKind.MODS, "Fabric", "1.21.1");
			Installed installed = LuckPerms.install(fabric, new Progress());
			assertEquals(List.of("LuckPerms-Fabric.jar", "fabric-api.jar"), ModrinthTest.names(fabric.mods()));
			assertTrue(installed.declared());
			assertTrue(LuckPerms.installed(fabric));

			assertFalse(LuckPerms.install(server(ServerKind.PLUGINS, "Paper", "26.4.1"), new Progress()).declared(), "seulement annoncé pour 26.4");
			site.requests.clear();
			ServerException e = assertThrows(ServerException.class, () -> LuckPerms.install(server(ServerKind.MODS, "NeoForge", "1.21.2"), new Progress()));
			assertEquals(Reason.NOT_AVAILABLE, e.reason());
			assertTrue(site.requests.isEmpty());
		}
	}

	@Test
	void givesTheHostEveryRight() {
		assertEquals(List.of("op Notch_1", "lp user 069a79f4-44e9-4726-a5be-fca90e38aaf5 permission set luckperms.* true"), LuckPerms.makeOwner(PLAYER, "Notch_1"));
		for (String name : List.of("", "a b", "a\nstop", "a;b", "é", "@a", "a".repeat(17), "a\n")) {
			assertThrows(IllegalArgumentException.class, () -> LuckPerms.makeOwner(PLAYER, name), name);
		}
	}
}
