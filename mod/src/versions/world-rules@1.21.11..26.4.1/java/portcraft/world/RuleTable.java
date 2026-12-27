package portcraft.world;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRuleTypeVisitor;
import net.minecraft.world.level.gamerules.GameRules;

/** Les règles du jeu, énumérées par Minecraft lui-même, pour 1.21.11 et suivantes. */
final class RuleTable {
	private RuleTable() {
	}

	/** À appeler sur le fil du serveur. */
	static List<WorldRule> read(MinecraftServer server) {
		List<WorldRule> found = new ArrayList<>();
		GameRules rules = server.overworld().getGameRules();
		rules.visitGameRuleTypes(new GameRuleTypeVisitor() {
			@Override
			public void visitBoolean(GameRule<Boolean> rule) {
				add(rule, true, 0, 1);
			}

			@Override
			public void visitInteger(GameRule<Integer> rule) {
				add(rule, false, furthest(rule, Integer.MIN_VALUE), furthest(rule, Integer.MAX_VALUE));
			}

			private <T> void add(GameRule<T> rule, boolean yesNo, int min, int max) {
				found.add(new WorldRule(rule.id(), rule.getDescriptionId(), rule.category().label(), yesNo, min, max,
						rule.getCommandResult(rule.defaultValue()), rule.getCommandResult(rules.get(rule))));
			}
		});
		return List.copyOf(found);
	}

	/** La borne d'une règle de ce côté : elle se lit autrement depuis 26.4, mais se trouve partout en essayant des valeurs. */
	private static int furthest(GameRule<Integer> rule, int limit) {
		if (accepts(rule, limit)) return limit;
		int good = rule.defaultValue();
		int bad = limit;
		while (Math.abs((long) good - bad) > 1) {
			int middle = (int) (((long) good + bad) / 2);
			if (accepts(rule, middle)) good = middle;
			else bad = middle;
		}
		return good;
	}

	private static boolean accepts(GameRule<Integer> rule, int value) {
		return rule.deserialize(Integer.toString(value)).result().isPresent();
	}
}
