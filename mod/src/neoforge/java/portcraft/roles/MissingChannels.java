package portcraft.roles;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Les paquets de mods qu'un ami ne peut pas recevoir, faute d'avoir le mod. NeoForge lève alors une erreur là où le mod envoie :
 * si celui-ci ne l'a pas prévu, elle arrête le monde de l'hôte. Pour un ami, mieux vaut un paquet perdu.
 */
public final class MissingChannels {
	private static final Logger LOGGER = LoggerFactory.getLogger("Portcraft");

	/** Les canaux que NeoForge a déjà refusés une fois. Ils ne passent que chez ceux qui les ont annoncés. */
	private static final Set<ResourceLocation> REFUSED = ConcurrentHashMap.newKeySet();

	private MissingChannels() {
	}

	/** Vrai si ce paquet est à laisser tomber. Peut être appelé depuis n'importe quel fil. */
	public static boolean drops(Packet<?> packet, ServerGamePacketListenerImpl connection) {
		if (!(packet instanceof ClientboundCustomPayloadPacket custom) || !fromElsewhere(connection.getConnection())) return false;
		ResourceLocation channel = custom.payload().type().id();
		if (NetworkRegistry.hasChannel(connection, channel)) return false;
		// Une erreur par paquet coûterait cher à l'hôte : NeoForge n'est interrogé qu'une fois par canal.
		if (REFUSED.contains(channel)) return true;
		try {
			// Sa propre règle, telle quelle : elle laisse aussi passer les canaux du jeu et du chargeur.
			NetworkRegistry.checkPacket(packet, connection);
			return false;
		} catch (UnsupportedOperationException e) {
			if (REFUSED.add(channel)) LOGGER.warn("Un ami n'a pas le mod du canal {} : ses paquets ne lui sont pas envoyés", channel);
			return true;
		}
	}

	/**
	 * Vrai pour quiconque n'est pas l'hôte, relié à l'intérieur même de son jeu. Tient encore après le départ d'un ami : un mod peut
	 * lui écrire un instant trop tard. Sans canal du tout, c'est un faux joueur créé par un mod.
	 */
	private static boolean fromElsewhere(Connection connection) {
		return connection.channel() != null && !connection.isMemoryConnection();
	}
}
