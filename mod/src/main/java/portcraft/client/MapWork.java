package portcraft.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import portcraft.roles.JsonFile;
import portcraft.server.Effort;
import portcraft.server.Pace;
import portcraft.server.Pregeneration;
import portcraft.server.Pregeneration.Tool;

/**
 * La préparation de la carte du monde solo en cours. Une à la fois, sur le fil du jeu. Elle est notée dans le dossier du monde : quitter la partie
 * ne fait que l'interrompre.
 */
public final class MapWork {
	private static final String FILE = "portcraft-carte.json";
	/** Le temps laissé à l'autre mod pour s'installer dans un monde qui s'ouvre. */
	private static final int LONGEST_WAIT = 20 * 90;

	/** Le monde suivi, et si ce qu'il fallait y commencer a été regardé. */
	private static IntegratedServer world;
	private static boolean looked;
	/** Vrai quand ce monde a commencé à se fermer. */
	private static volatile boolean closing;

	/** Là où la préparation a commencé. Elle n'en bouge plus, même si le joueur s'éloigne. */
	private record Place(String dimension, int x, int z) {
	}

	private static MapPlan plan;
	private static Place place;
	private static volatile MapTool tool;
	private static Pace pace;
	private static int waited;
	private static double part;
	/** Comment la dernière préparation de ce monde s'est finie. */
	private static MutableComponent news;

	private MapWork() {
	}

	/** Les mods présents qui savent le faire, le meilleur d'abord. */
	static List<Tool> tools() {
		List<Tool> tools = new ArrayList<>();
		if (HorizonsMap.available()) tools.add(Tool.DISTANT_HORIZONS);
		if (ChunkyMap.available()) tools.add(Tool.CHUNKY);
		return tools;
	}

	/** Faux dès que le monde se ferme : il n'y a alors plus qu'à tout enregistrer. Depuis n'importe quel fil. */
	public static boolean working() {
		return tool != null && !closing;
	}

	/** Vrai si Distant Horizons y travaille en ce moment : ses réglages sont alors ceux que le joueur a choisis pour ça. */
	static boolean horizons() {
		return tool instanceof HorizonsMap;
	}

	/** Ce qui se prépare, ou {@code null}. */
	static MapPlan plan() {
		return tool == null ? null : plan;
	}

	static int percent() {
		// Jamais « 100 % » avant la fin.
		return Math.min(99, (int) (part * 100));
	}

	/** Vrai tant que l'autre mod n'a pas vraiment commencé. */
	static boolean gettingReady() {
		return waited > 0;
	}

	/** La vitesse et le temps qui reste, ou {@code null} tant qu'on ne les connaît pas. */
	static Component pace() {
		double speed = pace.perSecond();
		if (speed <= 0) return null;
		String rounded = String.valueOf(speed < 10 ? Math.round(speed * 10) / 10.0 : Math.round(speed));
		if (Text.french()) rounded = rounded.replace('.', ',');
		long left = pace.left(Pregeneration.chunks(plan.radius()));
		return left < 0 ? MapText.PACE.get(rounded) : MapText.PACE_LEFT.get(rounded, MapText.time(left));
	}

	static Component news() {
		return news;
	}

	// ---- Commencer, changer, arrêter ----

	/** Autour du joueur, dans la dimension où il est. */
	static void start(Minecraft minecraft, MapPlan wanted) {
		if (tool != null || minecraft.player == null || minecraft.level == null) return;
		begin(minecraft, wanted, new Place(name(minecraft.level.dimension()), minecraft.player.getBlockX(), minecraft.player.getBlockZ()));
	}

	private static void begin(Minecraft minecraft, MapPlan wanted, Place where) {
		IntegratedServer server = minecraft.getSingleplayerServer();
		ServerLevel level = server == null ? null : level(server, where.dimension);
		if (level == null) {
			// Une dimension retirée avec son mod.
			if (server != null) forget(server);
			return;
		}
		news = null;
		plan = wanted;
		place = where;
		pace = new Pace();
		waited = 0;
		part = 0;
		MapTool chosen = wanted.tool() == Tool.DISTANT_HORIZONS ? new HorizonsMap(level, where.x, where.z, wanted.radius())
				: new ChunkyMap(level, where.dimension, where.x, where.z, Pregeneration.side(wanted.radius()) / 2);
		try {
			chosen.effort(wanted.effort());
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			chosen.stop();
			failed(minecraft, e);
			return;
		}
		tool = chosen;
		save(server);
		Sharing.LOGGER.info("Carte : préparation avec {}, {} blocs de côté, {}", wanted.tool().title(), Pregeneration.side(wanted.radius()), wanted.effort());
	}

	/** Change la part du processeur, sans rien perdre de ce qui est fait. */
	static void effort(Minecraft minecraft, Effort effort) {
		if (tool == null || plan.effort() == effort) return;
		plan = plan.with(effort);
		try {
			tool.effort(effort);
			save(world);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			end(minecraft);
			failed(minecraft, e);
		}
	}

	/** Le joueur n'en veut plus. */
	static void stop(Minecraft minecraft) {
		if (tool == null) return;
		end(minecraft);
		news = MapText.STOPPED.get();
		Sharing.LOGGER.info("Carte : préparation arrêtée par le joueur");
	}

	private static void end(Minecraft minecraft) {
		tool.stop();
		tool = null;
		IntegratedServer server = minecraft.getSingleplayerServer();
		if (server != null) forget(server);
	}

	private static void forget(IntegratedServer server) {
		try {
			Files.deleteIfExists(file(server));
		} catch (IOException e) {
			Sharing.LOGGER.warn("Carte : la préparation reprendra à tort à la prochaine ouverture du monde", e);
		}
	}

	private static void failed(Minecraft minecraft, Throwable problem) {
		Sharing.LOGGER.warn("Carte : {} a refusé la préparation", plan.tool().title(), problem);
		tell(minecraft, MapText.FAILED.get(plan.tool().title()).withStyle(ChatFormatting.RED));
	}

	// ---- Suivre ----

	/** Appelé à chaque tick du jeu, même en pause. */
	public static void tick(Minecraft minecraft) {
		IntegratedServer now = minecraft.getSingleplayerServer();
		if (now != world) {
			MapTool left = tool;
			if (left != null) left.stop();
			tool = null;
			news = null;
			world = now;
			looked = false;
			closing = false;
		}
		if (now == null || closing) return;
		if (tool != null) follow(minecraft);
		else if (!looked && playing(minecraft)) {
			looked = true;
			lookFor(minecraft, now);
		}
	}

	/** Vrai si aucun écran de chargement, ni aucun autre écran, n'attend le joueur. */
	private static boolean playing(Minecraft minecraft) {
		if (minecraft.player == null) return false;
		Screen current = Screens.current(minecraft);
		return current == null || current instanceof PauseScreen;
	}

	/** Ce que le joueur a demandé en créant ce monde, ou ce qui n'était pas fini quand il l'a quitté. */
	private static void lookFor(Minecraft minecraft, IntegratedServer server) {
		MapPlan asked = MapPlan.take();
		if (asked != null) {
			start(minecraft, asked);
			if (tool == null) return;
			if (asked.effort() == Effort.FULL) Screens.open(minecraft, new SoloMapScreen(null));
			else toast(minecraft, MapText.STARTED);
			return;
		}
		Saved saved = saved(server);
		if (saved == null || !tools().contains(saved.plan.tool())) return;
		// À fond, le joueur attendait sur un écran. Il revient peut-être pour jouer.
		begin(minecraft, saved.plan.effort() == Effort.FULL ? saved.plan.with(Effort.GENTLE) : saved.plan, saved.place);
		if (tool != null) toast(minecraft, MapText.RESUMED);
	}

	private static void follow(Minecraft minecraft) {
		MapTool.Stage stage;
		try {
			stage = tool.follow(minecraft.isPaused());
			// Le monde a commencé à se fermer entre-temps : cet arrêt-là n'est pas une fin, et le travail doit rester noté.
			if (closing) return;
			part = tool.part();
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			end(minecraft);
			failed(minecraft, e);
			return;
		}
		switch (stage) {
			case WAITING -> {
				if (++waited <= LONGEST_WAIT) return;
				end(minecraft);
				failed(minecraft, null);
			}
			case WORKING -> {
				waited = 0;
				pace.mark(System.currentTimeMillis(), part * Pregeneration.chunks(plan.radius()));
			}
			case DONE -> {
				end(minecraft);
				Sharing.LOGGER.info("Carte : prête");
				tell(minecraft, MapText.DONE.get().withStyle(ChatFormatting.GREEN));
			}
			case STOPPED -> {
				end(minecraft);
				Sharing.LOGGER.info("Carte : {} s'est arrêté avant la fin", plan.tool().title());
				tell(minecraft, MapText.INTERRUPTED.get(plan.tool().title()).withStyle(ChatFormatting.YELLOW));
			}
			case BUSY -> {
				end(minecraft);
				tell(minecraft, MapText.BUSY.get().withStyle(ChatFormatting.YELLOW));
			}
		}
	}

	/** Sur l'écran de la carte s'il est ouvert, dans le chat sinon : une notification couperait une phrase longue. */
	private static void tell(Minecraft minecraft, MutableComponent message) {
		news = message;
		if (Screens.current(minecraft) instanceof SoloMapScreen) return;
		Chat.show(minecraft, message);
	}

	private static void toast(Minecraft minecraft, MapText message) {
		Toasts.show(minecraft, Text.PORTCRAFT.get(), message.get());
	}

	/** Le monde va se fermer : l'autre mod doit s'arrêter avant, sinon il continue à demander des chunks à un monde qui n'est plus là. */
	public static void closing() {
		closing = true;
		MapTool running = tool;
		if (running != null) running.stop();
	}

	// ---- Dans le dossier du monde ----

	private static Path file(IntegratedServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve(FILE);
	}

	private static void save(IntegratedServer server) {
		JsonObject json = new JsonObject();
		json.addProperty("tool", plan.tool().name());
		json.addProperty("radius", plan.radius());
		json.addProperty("effort", plan.effort().name());
		json.addProperty("dimension", place.dimension);
		json.addProperty("x", place.x);
		json.addProperty("z", place.z);
		new JsonFile(file(server)).write(json);
	}

	private record Saved(MapPlan plan, Place place) {
	}

	/** {@code null} si rien n'était en cours. */
	private static Saved saved(IntegratedServer server) {
		if (!Files.exists(file(server))) return null;
		Saved[] found = new Saved[1];
		new JsonFile(file(server)).read(json -> {
			int radius = json.get("radius").getAsInt();
			if (!Pregeneration.RADII.contains(radius)) return;
			found[0] = new Saved(new MapPlan(Tool.valueOf(json.get("tool").getAsString()), radius, Effort.named(json.get("effort").getAsString())),
					new Place(json.get("dimension").getAsString(), json.get("x").getAsInt(), json.get("z").getAsInt()));
		});
		return found[0];
	}

	private static ServerLevel level(IntegratedServer server, String dimension) {
		for (ServerLevel level : server.getAllLevels()) if (name(level.dimension()).equals(dimension)) return level;
		return null;
	}

	/** « minecraft:overworld ». Lu dans son texte, « ResourceKey[minecraft:dimension / minecraft:overworld] » : la méthode qui le donne change de nom en 1.21.11. */
	private static String name(Object key) {
		String text = key.toString();
		return text.substring(text.lastIndexOf(' ') + 1, text.length() - 1);
	}
}
