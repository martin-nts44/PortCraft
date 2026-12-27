package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HostRightsTest {
	private static final UUID ACCOUNT = UUID.fromString("11111111-2222-4333-8444-555555555555");

	@TempDir
	Path folder;

	private SavedServer server() {
		return new SavedServer("un", "Essai", folder, Launch.jar("paper.jar"), ServerKind.PLUGINS, "Paper", "1.21.1", 2048, true);
	}

	private void addLuckPerms() throws IOException {
		Files.createDirectories(folder.resolve("plugins"));
		try (OutputStream out = Files.newOutputStream(folder.resolve("plugins/LuckPerms.jar")); ZipOutputStream jar = new ZipOutputStream(out)) {
			jar.putNextEntry(new ZipEntry("plugin.yml"));
			jar.write("name: LuckPerms\nversion: 5.5\nmain: me.lucko.Loader\n".getBytes(StandardCharsets.UTF_8));
			jar.closeEntry();
		}
	}

	@Test
	void givesOperatorOnlyOnce() throws IOException {
		assertEquals(List.of("op Alex"), HostRights.missing(server(), ACCOUNT, "Alex"));
		assertEquals(List.of(), HostRights.missing(server(), ACCOUNT, "Alex"));
		assertEquals(List.of("op Alex"), HostRights.all(server(), ACCOUNT, "Alex"));
	}

	@Test
	void givesLuckPermsWhenItComesLater() throws IOException {
		HostRights.missing(server(), ACCOUNT, "Alex");
		addLuckPerms();
		List<String> commands = HostRights.missing(server(), ACCOUNT, "Alex");
		assertFalse(commands.isEmpty());
		assertTrue(commands.stream().allMatch(command -> command.startsWith("lp ") && command.contains(ACCOUNT.toString())), commands.toString());
		assertEquals(List.of(), HostRights.missing(server(), ACCOUNT, "Alex"));
	}

	@Test
	void usesTheIdentifierTheServerWillSee() throws IOException {
		addLuckPerms();
		Files.writeString(folder.resolve("server.properties"), "online-mode=false\n");
		UUID invented = UUID.nameUUIDFromBytes("OfflinePlayer:Alex".getBytes(StandardCharsets.UTF_8));
		assertTrue(HostRights.all(server(), ACCOUNT, "Alex").stream().anyMatch(command -> command.contains(invented.toString())));
	}

	@Test
	void refusesNamesThatCouldBeCommands() {
		for (String name : List.of("", "a b", "Alex\nstop", "@a", "un_pseudo_bien_trop_long", "é")) {
			assertFalse(HostRights.accepts(name), name);
			assertThrows(IllegalArgumentException.class, () -> HostRights.missing(server(), ACCOUNT, name));
		}
		assertFalse(Files.exists(folder.resolve(HostRights.FILE)));
	}
}
