package portcraft.world;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import net.minecraft.client.server.IntegratedServer;
import net.minecraft.commands.CommandSourceStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Lire et changer les règles du jeu d'un monde solo. Le travail se fait sur le fil du serveur, qui tourne même en pause. */
public final class WorldRules {
	private static final Logger LOGGER = LoggerFactory.getLogger("Portcraft");

	private WorldRules() {
	}

	/** Toutes les règles de cette version de Minecraft. */
	public static CompletableFuture<List<WorldRule>> list(IntegratedServer server) {
		return CompletableFuture.supplyAsync(() -> RuleTable.read(server), server);
	}

	/**
	 * Change une règle, puis relit toute la liste : une commande refusée ne prévient pas.
	 * C'est le serveur qui la lance, et non l'hôte : les triches n'ont pas à être actives, et rien ne s'affiche dans la discussion.
	 */
	public static CompletableFuture<List<WorldRule>> set(IntegratedServer server, WorldRule rule, int value) {
		return CompletableFuture.supplyAsync(() -> {
			CommandSourceStack source = server.createCommandSourceStack();
			// Depuis 26.4, nul quand le monde se ferme.
			if (source != null) {
				server.getCommands().performPrefixedCommand(source.withSuppressedOutput(), "gamerule " + rule.name() + " " + rule.write(value));
			}
			return RuleTable.read(server);
		}, server);
	}

	/** Le résultat d'une demande terminée. Vide si le jeu, ou un autre mod, a échoué. */
	public static List<WorldRule> result(CompletableFuture<List<WorldRule>> done) {
		try {
			return done.join();
		} catch (CompletionException | CancellationException e) {
			LOGGER.warn("Réglages du monde : les règles du jeu n'ont pas pu être lues", e);
			return List.of();
		}
	}
}
