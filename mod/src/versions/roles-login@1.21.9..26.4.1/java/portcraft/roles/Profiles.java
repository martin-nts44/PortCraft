package portcraft.roles;

import java.util.UUID;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import portcraft.core.Skins;

/** Ce que dit le profil d'un joueur, pour Minecraft 1.21.9 et suivantes. */
public final class Profiles {
	private Profiles() {
	}

	/** Voir {@link Skins#onlyHere}. */
	static boolean onlyHere(GameProfile profile) {
		return profile.properties().get("textures").stream().anyMatch(skin -> Skins.onlyHere(skin.value()));
	}

	/** Le même joueur, avec son apparence, sous l'identifiant de ses visites précédentes. Voir {@link Players#account}. */
	public static GameProfile lasting(MinecraftServer server, Connection connection, GameProfile profile) {
		UUID account = Players.account(server, connection.getRemoteAddress(), profile.id(), profile.name());
		if (account.equals(profile.id())) return profile;
		return new GameProfile(account, profile.name(), profile.properties());
	}
}
