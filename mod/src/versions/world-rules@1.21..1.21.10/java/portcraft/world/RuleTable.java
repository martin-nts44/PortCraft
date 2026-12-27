package portcraft.world;

import java.util.ArrayList;
import java.util.List;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;

/** Les règles du jeu, énumérées par Minecraft lui-même, pour 1.21 à 1.21.10. */
final class RuleTable {
	private RuleTable() {
	}

	/** À appeler sur le fil du serveur. */
	static List<WorldRule> read(MinecraftServer server) {
		List<WorldRule> found = new ArrayList<>();
		GameRules rules = server.getGameRules();
		rules.visitGameRuleTypes(new GameRules.GameRuleTypeVisitor() {
			@Override
			public void visitBoolean(GameRules.Key<GameRules.BooleanValue> key, GameRules.Type<GameRules.BooleanValue> type) {
				add(key, type, true, 0, 1);
			}

			@Override
			public void visitInteger(GameRules.Key<GameRules.IntegerValue> key, GameRules.Type<GameRules.IntegerValue> type) {
				if (!(type.createArgument("value").getType() instanceof IntegerArgumentType bounds)) return;
				// Le jeu accepte ici des nombres négatifs qui n'ont aucun sens ; il les refuse à partir de 1.21.11.
				add(key, type, false, Math.max(0, bounds.getMinimum()), bounds.getMaximum());
			}

			private <T extends GameRules.Value<T>> void add(GameRules.Key<T> key, GameRules.Type<T> type, boolean yesNo, int min, int max) {
				found.add(new WorldRule(key.getId(), key.getDescriptionId(), Component.translatable(key.getCategory().getDescriptionId()), yesNo, min, max,
						type.createRule().getCommandResult(), rules.getRule(key).getCommandResult()));
			}
		});
		return List.copyOf(found);
	}
}
