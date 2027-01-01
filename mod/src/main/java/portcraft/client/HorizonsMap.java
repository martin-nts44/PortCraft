package portcraft.client;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import com.google.common.cache.Cache;
import net.minecraft.server.level.ServerLevel;
import portcraft.Platform;
import portcraft.server.Effort;
import portcraft.server.Throttle;

/**
 * Avec Distant Horizons, à partir de sa version 3.0. Sa commande « /dh pregen » n'existe que sur un serveur, mais ce qu'elle lance marche aussi
 * dans un monde solo. Ses réglages ne changent que le temps du travail, et jamais dans son fichier.
 */
final class HorizonsMap implements MapTool {
	private static final String MOD = "com.seibel.distanthorizons.";
	private static final String PREGEN = MOD + "core.generation.PregenManager";
	private static final String WORLD = "Common$WorldGenerator";
	private static final String THREADS = "Common$MultiThreading";

	private record Setting(String group, String name) {
	}

	private final ServerLevel level;
	private final int x;
	private final int z;
	private final int radius;
	private final Set<Setting> changed = new LinkedHashSet<>();
	private volatile Effort effort = Effort.GENTLE;
	private Throttle throttle;
	/** Vrai s'il doit s'arrêter quand le serveur a du retard. {@code null} tant que rien n'est réglé. */
	private Boolean careful;
	private int ticks;
	private volatile CompletableFuture<?> run;
	private volatile boolean stopped;

	/** @param radius en chunks ; le reste en blocs */
	HorizonsMap(ServerLevel level, int x, int z, int radius) {
		this.level = level;
		this.x = x;
		this.z = z;
		this.radius = radius;
	}

	static boolean available() {
		return Platform.isModLoaded("distanthorizons") && OtherMods.exists(PREGEN);
	}

	@Override
	public void effort(Effort effort) throws ReflectiveOperationException {
		this.effort = effort;
		throttle = new Throttle(effort, Runtime.getRuntime().availableProcessors());
		share();
	}

	private void share() throws ReflectiveOperationException {
		set(THREADS, "numberOfThreads", throttle.threads());
		set(THREADS, "threadRunTimeRatio", throttle.busy());
	}

	/**
	 * Dans le mode choisi, ses fils attendent surtout que Minecraft crée les chunks : leur nombre dit combien il en demande à la fois. Trop peu, et un gros
	 * processeur reste à moitié libre.
	 */
	private void adapt(boolean paused) throws ReflectiveOperationException {
		// En pause, la durée des ticks ne change plus : un retard d'avant la pause durerait toujours.
		long tick = paused ? 0 : level.getServer().getAverageTickTimeNanos();
		if (!throttle.follow(Throttle.load(), tick, OtherMods.crowded())) return;
		share();
		Sharing.LOGGER.debug("Carte : {} fils pour Distant Horizons", throttle.threads());
	}

	@Override
	public Stage follow(boolean paused) throws ReflectiveOperationException {
		if (stopped) return Stage.STOPPED;
		if (careful == null) prepare();
		// D'origine, il attend que le serveur ne soit plus en retard. Utile à quelqu'un qui joue, mais en pause, le serveur ne se mesure plus : un retard
		// d'avant la pause durerait toujours. Et ranger des chunks compte comme un retard, même quand les ticks arrivent à l'heure.
		boolean care = !paused && effort == Effort.GENTLE;
		if (careful == null || careful != care) {
			careful = care;
			set(WORLD, "limitIfServerUnhealthy", care ? null : Boolean.FALSE);
		}
		if (run == null && !launch()) return Stage.WAITING;
		if (!run.isDone()) {
			// Un morceau raté occupe sa place pendant deux minutes, puis la rend, mais seulement si quelqu'un vient y regarder.
			if (++ticks % 20 == 0) adapt(paused);
			if (ticks % 100 == 0 && field(run, "pendingGenerations") instanceof Cache<?, ?> places) places.cleanUp();
			return Stage.WORKING;
		}
		boolean done = !run.isCompletedExceptionally();
		stop();
		return done ? Stage.DONE : Stage.STOPPED;
	}

	private void prepare() throws ReflectiveOperationException {
		// Le nom a changé avec la version 3.3.
		if (!set(WORLD, "generatorPlan", constant("EDhApiGeneratorPlan", "CHUNKS_ONLY"))) set(WORLD, "enableDistantGeneration", Boolean.TRUE);
		// Le seul mode qui enregistre les chunks dans le monde, structures comprises. Les autres ne gardent qu'une image de loin.
		Object saved = constant("EDhApiDistantGeneratorMode", "INTERNAL_SERVER");
		if (!set(WORLD, "chunkGeneratorMode", saved)) set(WORLD, "distantGeneratorMode", saved);
		// Sinon il fabriquerait aussi tout ce qui se voit autour du joueur, au-delà de la taille choisie.
		set(WORLD, "generationCenterChunkX", x >> 4);
		set(WORLD, "generationCenterChunkZ", z >> 4);
		set(WORLD, "generationMaxChunkRadius", radius);
		// Ce mode lui fait conseiller un autre mod dans le chat, alors que c'est nous qui l'avons choisi.
		set("Common$Logging$Warning", "showSlowWorldGenSettingWarnings", Boolean.FALSE);
	}

	/** Faux tant qu'il n'a pas chargé ce monde, ou pas encore ouvert sa file d'attente : sans elle, chaque morceau serait perdu. */
	private boolean launch() throws ReflectiveOperationException {
		Object world = Class.forName(MOD + "core.api.internal.SharedApi").getMethod("tryGetDhServerWorld").invoke(null);
		Object wrapper = world == null ? null : wrapper();
		if (wrapper == null) return false;
		Object loaded = named(Class.forName(MOD + "core.world.IDhWorld"), "getLevel", 1).invoke(world, wrapper);
		if (loaded == null) return false;
		Object provider = Class.forName(MOD + "core.level.IDhLevel").getMethod("getFullDataProvider").invoke(loaded);
		if (((AtomicReference<?>) field(provider, "worldGenQueueRef")).get() == null) return false;
		Object manager = Class.forName(PREGEN).getConstructor().newInstance();
		Method start = named(manager.getClass(), "startPregen", 3);
		Object center = start.getParameterTypes()[1].getConstructor(int.class, int.class).newInstance(x, z);
		run = (CompletableFuture<?>) start.invoke(manager, wrapper, center, radius);
		return true;
	}

	/** Ce monde, tel que Distant Horizons le connaît. */
	private Object wrapper() throws ReflectiveOperationException {
		Object worlds = Class.forName(MOD + "api.DhApi$Delayed").getField("worldProxy").get(null);
		if (worlds == null) return null;
		Method original = Class.forName(MOD + "api.interfaces.IDhApiUnsafeWrapper").getMethod("getWrappedMcObject");
		try {
			for (Object each : (Iterable<?>) Class.forName(MOD + "api.interfaces.world.IDhApiWorldProxy").getMethod("getAllLoadedLevelWrappers").invoke(worlds)) {
				if (original.invoke(each) == level) return each;
			}
		} catch (InvocationTargetException e) {
			// Aucun monde encore chargé : il le dit ainsi.
			if (!(e.getCause() instanceof IllegalStateException)) throw e;
		}
		return null;
	}

	@Override
	public double part() throws ReflectiveOperationException {
		if (run == null) return 0;
		int total = (int) field(run, "sectionsToGenerate");
		return total <= 0 ? 0 : Math.min(1, ((Number) field(run, "nextSectionSpiralIndex")).doubleValue() / total);
	}

	@Override
	public void stop() {
		stopped = true;
		CompletableFuture<?> running = run;
		if (running != null) running.cancel(true);
		synchronized (changed) {
			for (Setting each : changed) {
				try {
					OtherMods.horizons(each.group, each.name, null);
				} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
					Sharing.LOGGER.warn("Carte : réglage {} non rendu à Distant Horizons", each.name, e);
				}
			}
			changed.clear();
		}
	}

	/** Faux si cette version n'a pas ce réglage. */
	private boolean set(String group, String name, Object value) throws ReflectiveOperationException {
		synchronized (changed) {
			if (stopped || !OtherMods.horizons(group, name, value)) return false;
			changed.add(new Setting(group, name));
			return true;
		}
	}

	/** {@code null} si cette version ne connaît pas ce type. */
	@SuppressWarnings({"unchecked", "rawtypes"})
	private static Object constant(String type, String name) {
		try {
			return Enum.valueOf((Class) Class.forName(MOD + "api.enums.worldGeneration." + type), name);
		} catch (ClassNotFoundException old) {
			return null;
		}
	}

	private static Method named(Class<?> type, String name, int parameters) throws NoSuchMethodException {
		for (Method method : type.getMethods()) {
			if (method.getName().equals(name) && method.getParameterCount() == parameters && !method.isBridge()) return method;
		}
		throw new NoSuchMethodException(type.getName() + "." + name);
	}

	private static Object field(Object owner, String name) throws ReflectiveOperationException {
		for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
			for (Field field : type.getDeclaredFields()) {
				if (!field.getName().equals(name)) continue;
				field.setAccessible(true);
				return field.get(owner);
			}
		}
		throw new NoSuchFieldException(owner.getClass().getName() + "." + name);
	}
}
