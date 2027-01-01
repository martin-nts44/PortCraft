package portcraft.client;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import portcraft.Platform;
import portcraft.server.Effort;

/**
 * Avec Chunky. Il n'a pas de réglage pour le processeur : il demande cinquante chunks à la fois, quoi qu'il arrive. Ici, sa propre liste de chunks
 * le fait attendre son tour.
 */
final class ChunkyMap implements MapTool {
	private static final String MOD = "org.popcraft.chunky.";
	/** Ne jamais le bloquer pour de bon, même si le jeu reste lent. */
	private static final long LONGEST_WAIT = TimeUnit.SECONDS.toNanos(30);
	/**
	 * Tant qu'on lui demande des chunks sans arrêt, le jeu remet à plus tard la libération des anciens, et la mémoire se remplit. Au-delà du premier
	 * nombre, Chunky attend donc qu'il n'en reste plus que le second.
	 */
	private static final int MOST_KEPT = 4000;
	private static final int FEW_KEPT = 1500;
	/** Ce que le jeu garde autour de ce que voit un joueur, en chunks : les voisins à moitié faits. */
	private static final int AROUND = 12;
	/** Au-delà, un tick du serveur prend presque tout son temps, qui est de 50 ms : le joueur va le sentir. */
	private static final long SLOW_TICK = TimeUnit.MILLISECONDS.toNanos(40);

	private final ServerLevel level;
	private final MinecraftServer server;
	private final String world;
	private final double x;
	private final double z;
	private final double radius;
	private volatile Effort effort = Effort.GENTLE;
	private volatile boolean paused;
	private volatile boolean stopped;
	/** Vrai quand il a demandé son dernier chunk. */
	private volatile boolean exhausted;
	private Object chunky;
	private volatile Object task;
	private long total;
	/** Les chunks demandés. Seul son fil y touche, comme à la suite. */
	private long asked;
	private boolean tidying;
	/** Des chunks gardés par quelqu'un d'autre, et qu'il ne sert à rien d'attendre. */
	private int notOurs;

	/** Tout en blocs. */
	ChunkyMap(ServerLevel level, String world, int x, int z, int radius) {
		this.level = level;
		this.server = level.getServer();
		this.world = world;
		this.x = x;
		this.z = z;
		this.radius = radius;
	}

	static boolean available() {
		return Platform.isModLoaded("chunky") && OtherMods.exists(MOD + "ChunkyProvider");
	}

	@Override
	public void effort(Effort effort) {
		this.effort = effort;
	}

	@Override
	public Stage follow(boolean paused) throws ReflectiveOperationException {
		if (stopped) return Stage.STOPPED;
		this.paused = paused;
		if (task == null) return launch();
		if (tasks().containsValue(task)) return Stage.WORKING;
		stopped = true;
		return exhausted ? Stage.DONE : Stage.STOPPED;
	}

	/** Comme le fait son interface pour les autres mods, mais avec notre liste avant de le laisser partir. */
	private Stage launch() throws ReflectiveOperationException {
		try {
			chunky = Class.forName(MOD + "ChunkyProvider").getMethod("get").invoke(null);
		} catch (InvocationTargetException e) {
			// Il le dit ainsi tant que le monde n'a pas fini de s'ouvrir.
			if (e.getCause() instanceof IllegalStateException) return Stage.WAITING;
			throw e;
		}
		Object place = ((Optional<?>) named(Class.forName(MOD + "util.Input"), "tryWorld", 2).invoke(null, chunky, world)).orElse(null);
		if (place == null) return Stage.WAITING;
		String name = (String) Class.forName(MOD + "platform.World").getMethod("getName").invoke(place);
		Object other = tasks().get(name);
		// Arrêtée à l'instant, elle finit de se retirer. Elle retirerait aussi la nôtre, rangée sous le même nom.
		if (other != null) return (boolean) call(other, "isCancelled") ? Stage.WAITING : Stage.BUSY;

		Object selection = named(Class.forName(MOD + "Selection"), "builder", 2).invoke(null, chunky, place);
		call(selection, "shape", "square");
		call(selection, "center", x, z);
		call(selection, "radiusX", radius);
		call(selection, "radiusZ", radius);
		// Du centre vers le bord : arrêtée en route, la carte sert déjà.
		call(selection, "pattern", named(Class.forName(MOD + "util.Parameter"), "of", 1).invoke(null, "concentric"));
		Object ready = call(selection, "build");
		Object made = Class.forName(MOD + "GenerationTask").getConstructor(chunky.getClass(), ready.getClass()).newInstance(chunky, ready);
		slowDown(made);
		tasks().put(name, made);
		call(call(chunky, "getScheduler"), "runTask", made);
		task = made;
		return Stage.WORKING;
	}

	private void slowDown(Object made) throws ReflectiveOperationException {
		Class<?> type = Class.forName(MOD + "iterator.ChunkIterator");
		Field list = made.getClass().getDeclaredField("chunkIterator");
		list.setAccessible(true);
		Object real = list.get(made);
		total = (long) type.getMethod("total").invoke(real);
		Method count = made.getClass().getMethod("getCount");
		list.set(made, Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (self, method, values) -> {
			if (method.getName().equals("next")) waitTurn(made, count);
			try {
				Object answer = method.invoke(real, values);
				if (method.getName().equals("hasNext") && Boolean.FALSE.equals(answer)) exhausted = true;
				return answer;
			} catch (InvocationTargetException e) {
				throw e.getCause();
			}
		}));
	}

	/** Sur le fil de Chunky : attend que les chunks déjà demandés soient presque tous faits. */
	private void waitTurn(Object made, Method count) throws ReflectiveOperationException {
		long since = System.nanoTime();
		try {
			while (!stopped && tooMany(made, count)) {
				if (System.nanoTime() - since > LONGEST_WAIT) {
					if (tidying) notOurs += MOST_KEPT;
					tidying = false;
					break;
				}
				Thread.sleep(2);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		asked++;
	}

	private boolean tooMany(Object made, Method count) throws ReflectiveOperationException {
		int view = 2 * (server.getPlayerList().getViewDistance() + AROUND) + 1;
		int kept = level.getChunkSource().getLoadedChunksCount() - view * view * Math.max(1, server.getPlayerCount()) - notOurs;
		if (kept > MOST_KEPT) tidying = true;
		else if (kept < FEW_KEPT) tidying = false;
		if (tidying) return true;
		Effort now = effort;
		if (now.atOnce() == 0) return false;
		if (asked - (long) count.invoke(made) >= now.atOnce()) return true;
		return now == Effort.GENTLE && !paused && server.getAverageTickTimeNanos() > SLOW_TICK;
	}

	@Override
	public double part() throws ReflectiveOperationException {
		Object running = task;
		return running == null || total <= 0 ? 0 : Math.min(1, ((Number) call(running, "getCount")).doubleValue() / total);
	}

	@Override
	public void stop() {
		stopped = true;
		if (task == null) return;
		try {
			// « Annulée », et non « en pause » : c'est Portcraft qui la reprendra, pas lui. Elle se retire elle-même de sa liste.
			call(task, "stop", true);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			Sharing.LOGGER.warn("Carte : Chunky n'a pas pu être arrêté", e);
		}
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> tasks() throws ReflectiveOperationException {
		return (Map<String, Object>) call(chunky, "getGenerationTasks");
	}

	private static Object call(Object target, String name, Object... values) throws ReflectiveOperationException {
		return named(target.getClass(), name, values.length).invoke(target, values);
	}

	private static Method named(Class<?> type, String name, int parameters) throws NoSuchMethodException {
		for (Method method : type.getMethods()) {
			if (method.getName().equals(name) && method.getParameterCount() == parameters && !method.isBridge()) return method;
		}
		throw new NoSuchMethodException(type.getName() + "." + name);
	}
}
