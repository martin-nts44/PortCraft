package portcraft.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.ChatFormatting;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.world.WorldRule;

/**
 * Les règles du jeu les plus utiles, de la plus demandée à la plus rare, avec un nom et une explication simples.
 * Les autres gardent le nom et le texte donnés par Minecraft. Une règle absente de la version en cours est ignorée.
 */
enum RuleText {
	KEEP_INVENTORY("keepInventory", "keep_inventory", "Keep inventory on death", "Garder l'inventaire à la mort",
			"A player who dies keeps their items and experience.", "Un joueur qui meurt garde ses objets et son expérience."),
	SLEEPERS("playersSleepingPercentage", "players_sleeping_percentage", 100, "Sleepers needed to skip the night (%)", "Dormeurs pour passer la nuit (%)",
			"100: everyone must sleep. 50: half of the players. 0: one is enough.", "100 : tout le monde doit dormir. 50 : la moitié des joueurs. 0 : un seul suffit."),
	PVP("pvp", "pvp", "Fights between players", "Combats entre joueurs",
			"Whether players can hurt each other.", "Les joueurs peuvent-ils se blesser entre eux ?"),
	GRIEFING("mobGriefing", "mob_griefing", "Creatures damage blocks", "Créatures qui abîment les blocs",
			"Creeper holes, blocks taken by Endermen... If not, villagers also stop farming.",
			"Trous des creepers, blocs pris par les Endermen... Si non, les villageois ne cultivent plus non plus."),
	DAY_CYCLE("doDaylightCycle", "advance_time", "Day and night cycle", "Cycle du jour et de la nuit",
			"If not, the time of day stops.", "Si non, l'heure s'arrête."),
	WEATHER("doWeatherCycle", "advance_weather", "Changing weather", "Météo changeante",
			"If not, the current weather stays.", "Si non, le temps qu'il fait ne change plus."),
	FIRE("doFireTick", "", "Fire spreads", "Propagation du feu",
			"If not, fire no longer burns blocks.", "Si non, le feu ne brûle plus les blocs."),
	FIRE_DISTANCE("", "fire_spread_radius_around_player", "Fire spreads around players (blocks)", "Propagation du feu (en blocs)",
			"How far from a player fire can spread. 0: it no longer spreads. -1: everywhere.",
			"Jusqu'où le feu se propage autour d'un joueur. 0 : il ne se propage plus. -1 : partout."),
	HEALING("naturalRegeneration", "natural_health_regeneration", "Natural healing", "Régénération de la vie",
			"If not, eating no longer heals. Potions and golden apples still do.", "Si non, manger ne soigne plus. Restent les potions et les pommes dorées."),
	MONSTERS("spawnMonsters", "spawn_monsters", "Monsters", "Monstres",
			"Zombies, skeletons, creepers... If not, no new one appears, except near monster spawners.", "Zombies, squelettes, creepers... Si non, il n'en vient plus de nouveaux, sauf près des cages à monstres."),
	CREATURES("doMobSpawning", "spawn_mobs", "All creatures", "Toutes les créatures",
			"Monsters and animals. If not, no new one appears by itself, except near monster spawners. You can still breed animals. Minecraft can't remove animals only.",
			"Monstres et animaux. Si non, il n'en vient plus de nouveaux, sauf près des cages à monstres. L'élevage marche encore. Minecraft ne sait pas enlever les animaux seuls."),
	PHANTOMS("doInsomnia", "spawn_phantoms", "Phantoms", "Phantoms",
			"They attack players who haven't slept for three nights.", "Ils attaquent ceux qui n'ont pas dormi depuis trois nuits."),
	RESPAWN("doImmediateRespawn", "immediate_respawn", "Respawn at once", "Réapparaître aussitôt",
			"Skips the death screen.", "Sans passer par l'écran de mort."),
	FALLS("fallDamage", "fall_damage", "Fall damage", "Dégâts de chute",
			"If not, falling no longer hurts.", "Si non, tomber ne fait plus mal."),
	GROWTH("randomTickSpeed", "random_tick_speed", 1000, "Plant growth speed", "Vitesse de pousse des plantes",
			"Higher, everything grows faster, but the game slows down. 0: nothing grows.",
			"Plus haut, tout pousse plus vite, mais le jeu ralentit. 0 : plus rien ne pousse."),
	TNT("tntExplodes", "tnt_explodes", "TNT explodes", "Explosion de la TNT",
			"If not, TNT can no longer be lit.", "Si non, la TNT ne s'allume plus."),
	NETHER("allowEnteringNetherUsingPortals", "allow_entering_nether_using_portals", "Way to the Nether", "Accès au Nether",
			"If not, portals no longer lead there.", "Si non, les portails n'y mènent plus."),
	LOCATOR("locatorBar", "locator_bar", "Bar showing where players are", "Barre qui situe les joueurs",
			"In place of the experience bar, it shows which way the others are.", "À la place de la barre d'expérience, elle montre de quel côté sont les autres."),
	DEATHS("showDeathMessages", "show_death_messages", "Announce deaths", "Annoncer les morts",
			"In everyone's chat.", "Dans la discussion de tout le monde."),
	ADVANCEMENTS("announceAdvancements", "show_advancement_messages", "Announce advancements", "Annoncer les progrès",
			"In everyone's chat. Advancements are earned either way.", "Dans la discussion de tout le monde. Les progrès se gagnent dans tous les cas."),
	ARRIVAL("spawnRadius", "respawn_radius", "Arrival area (blocks)", "Zone d'arrivée (en blocs)",
			"Those without a bed appear at random, at most this far from the spawn point.",
			"Ceux qui n'ont pas de lit apparaissent au hasard, au plus à cette distance du point d'apparition."),
	COMMAND_BLOCKS("commandBlocksEnabled", "command_blocks_work", "Command blocks", "Blocs de commande",
			"If not, those already placed no longer do anything.", "Si non, ceux qui sont déjà posés ne font plus rien.");

	private static final Map<String, RuleText> BY_NAME = new HashMap<>();

	static {
		for (RuleText text : values()) {
			BY_NAME.put(text.before, text);
			BY_NAME.put(text.since, text);
		}
	}

	/** Le nom dans les commandes jusqu'à 1.21.10, puis depuis 1.21.11. Vide si la règle n'existe pas de ce côté. */
	private final String before;
	private final String since;
	/** Au-delà, le jeu n'y gagne rien ou devient injouable. */
	private final int max;
	private final String english;
	private final String french;
	private final String englishHelp;
	private final String frenchHelp;

	RuleText(String before, String since, String english, String french, String englishHelp, String frenchHelp) {
		this(before, since, Integer.MAX_VALUE, english, french, englishHelp, frenchHelp);
	}

	RuleText(String before, String since, int max, String english, String french, String englishHelp, String frenchHelp) {
		this.before = before;
		this.since = since;
		this.max = max;
		this.english = english;
		this.french = french;
		this.englishHelp = englishHelp;
		this.frenchHelp = frenchHelp;
	}

	/** Cette règle dans la version en cours, ou {@code null} si elle n'y existe pas. */
	WorldRule in(List<WorldRule> rules) {
		for (WorldRule rule : rules) if (BY_NAME.get(rule.name()) == this) return rule;
		return null;
	}

	static MutableComponent nameOf(WorldRule rule) {
		RuleText text = BY_NAME.get(rule.name());
		if (text != null) return Text.pick(text.english, text.french);
		// Une règle ajoutée par un mod n'est pas toujours traduite.
		return Language.getInstance().has(rule.key()) ? Component.translatable(rule.key()) : Text.literal(rule.name());
	}

	/** L'explication seule. Vide si personne n'en donne. */
	static MutableComponent about(WorldRule rule) {
		RuleText text = BY_NAME.get(rule.name());
		if (text != null) return Text.pick(text.englishHelp, text.frenchHelp);
		String key = rule.key() + ".description";
		return Language.getInstance().has(key) ? Component.translatable(key) : Component.empty();
	}

	/** L'explication, la valeur d'origine et le nom employé dans les commandes, pour une infobulle. */
	static Component helpFor(WorldRule rule) {
		MutableComponent about = about(rule);
		MutableComponent help = about.getString().isEmpty() ? Component.empty() : Component.empty().append(about).append("\n");
		return help.append(WorldText.RULE_ORIGINAL.get(answer(rule, rule.initial())).withStyle(ChatFormatting.GRAY)).append("\n")
				.append(WorldText.RULE_NAME.get(rule.name()).withStyle(ChatFormatting.GRAY));
	}

	static String answer(WorldRule rule, int value) {
		return rule.yesNo() ? yesNo(value != 0) : Integer.toString(value);
	}

	static String yesNo(boolean yes) {
		return (yes ? Text.YES : Text.NO).get().getString();
	}

	static int max(WorldRule rule) {
		RuleText text = BY_NAME.get(rule.name());
		return text == null ? rule.max() : Math.min(text.max, rule.max());
	}
}
