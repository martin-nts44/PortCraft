package portcraft.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class SkinsTest {
	private static String textures(String json) {
		return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
	}

	private static String skin(String url) {
		return textures("{\"profileName\":\"Alex\",\"textures\":{\"SKIN\":{\"url\":\"" + url + "\",\"metadata\":{\"model\":\"slim\"}}}}");
	}

	private static String direct(String address) {
		return Skins.direct(URI.create(address)).toString();
	}

	@Test
	void findsTheRealAddressBehindAnOfflineLauncher() {
		assertEquals("https://sessionserver.mojang.com", direct("http://127.0.0.1:50957/https/sessionserver.mojang.com"));
		assertEquals("https://api.minecraftservices.com/a/b", direct("http://localhost:1/https/api.minecraftservices.com/a/b"));
		assertEquals("https://exemple.fr/a%20b?c=d%26e", direct("http://127.0.0.1:1/https/exemple.fr/a%20b?c=d%26e"));
	}

	@Test
	void leavesOtherAddressesAlone() {
		for (String same : new String[] {"https://sessionserver.mojang.com", "https://exemple.fr/https/sessionserver.mojang.com", "http://127.0.0.1:80", "http://127.0.0.1:80/https/",
				"http://127.0.0.1:80/http/exemple.fr", "mailto:a@exemple.fr"}) assertEquals(same, direct(same));
	}

	@Test
	void knowsASkinThatOnlyThisPcCanOpen() {
		assertTrue(Skins.onlyHere(skin("http://localhost:25555/yggdrasil/textures?href=C%3A%5CUsers%5CAlex%5Cskin.png")));
		assertTrue(Skins.onlyHere(skin("http://127.0.0.1:8080/skin.png")));
		assertTrue(Skins.onlyHere(skin("http://[::1]:8080/skin.png")));
	}

	@Test
	void keepsASkinThatFriendsCanSee() {
		assertFalse(Skins.onlyHere(skin("http://textures.minecraft.net/texture/abc")));
		assertFalse(Skins.onlyHere(skin("https://localhost.exemple.fr/skin.png")));
	}

	@Test
	void copesWithAPlayerWithoutASkin() {
		for (String odd : new String[] {"", "pas du base64 !", textures("[]"), textures("{}"), textures("{\"textures\":{}}"), textures("{\"textures\":{\"SKIN\":{}}}"),
				textures("{\"textures\":{\"SKIN\":{\"url\":null}}}"), textures("{\"textures\":[]}"), skin("pas une adresse")}) assertFalse(Skins.onlyHere(odd), odd);
	}
}
