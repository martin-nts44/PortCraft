package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;
import portcraft.server.Hybrids.Page;
import portcraft.server.Hybrids.Trust;

class HybridsTest {
	private static List<String> names(String gameVersion, boolean neoForge) {
		return Hybrids.pages(gameVersion, neoForge).stream().map(page -> page.program().name()).toList();
	}

	@Test
	void proposesOnlyWhatExists() {
		assertEquals(List.of("Arclight", "Youer"), names("1.21.1", true));
		for (String version : List.of("1.21", "1.21.1", "1.21.11", "26.1", "26.1.1", "26.1.2", "26.3")) assertEquals(List.of("Arclight"), names(version, false));
		for (String version : List.of("1.21.2", "1.21.3", "1.21.4", "1.21.5", "1.21.6", "1.21.7", "1.21.8", "1.21.9", "1.21.10", "26.2", "26.4", "26.4.1", "27.1")) {
			assertEquals(List.of(), names(version, false), version);
		}
		assertEquals(List.of(), names("1.21.4", true));
	}

	@Test
	void theYoungestVersionIsMarkedAsRisky() {
		assertEquals(Trust.LOW, Hybrids.pages("26.3", false).get(0).trust());
		assertEquals(Trust.FAIR, Hybrids.pages("26.1.2", false).get(0).trust());
	}

	@Test
	void everyPageIsEncryptedAndExplained() {
		for (Page page : Hybrids.pages("1.21.1", true)) {
			assertEquals("https", URI.create(page.program().page()).getScheme());
			assertFalse(page.program().license().isBlank());
			assertFalse(page.note().english().isBlank());
			assertFalse(page.note().french().isBlank());
		}
	}
}
