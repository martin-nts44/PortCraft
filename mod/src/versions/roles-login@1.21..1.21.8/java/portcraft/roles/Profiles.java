package portcraft.roles;

import com.mojang.authlib.GameProfile;
import portcraft.core.Skins;

/** Ce que dit le profil d'un joueur, pour Minecraft 1.21 à 1.21.8. */
final class Profiles {
	private Profiles() {
	}

	/** Voir {@link Skins#onlyHere}. */
	static boolean onlyHere(GameProfile profile) {
		return profile.getProperties().get("textures").stream().anyMatch(skin -> Skins.onlyHere(skin.value()));
	}
}
