package portcraft.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import portcraft.server.Property;
import portcraft.server.Property.Category;
import portcraft.server.RunningServer;
import portcraft.server.RunningServer.Phase;
import portcraft.server.SavedServer;
import portcraft.server.ServerProperties;
import portcraft.server.SettingsFile;

/**
 * Les réglages d'un serveur pendant que le joueur les change, communs à tous les écrans qui les montrent. Tout s'appelle sur le fil du
 * jeu ; le fichier, lui, est lu et écrit ailleurs, un changement après l'autre.
 */
final class PropertyEditor {
	private static final int REREAD_TICKS = 60;
	private static final String DEFAULT_WORLD = "world";
	/** Le monde normal n'a pas besoin d'être nommé : c'est là que la console envoie ses commandes. */
	private static final List<String> OTHER_DIMENSIONS = List.of("the_nether", "the_end");

	private SavedServer server;
	/** {@code null} tant que le fichier n'a pas été lu. Contient déjà les changements en cours d'enregistrement. */
	private Map<String, String> values;
	private List<Property> properties = List.of();
	private boolean file;
	private boolean world;
	private boolean elsewhere;
	private PropertyText problem;
	/** Les valeurs lues à l'ouverture, pour revenir en arrière sur ce que Portcraft ne connaît pas. */
	private Map<String, String> first;
	/** Ce que le serveur en marche peut appliquer tout de suite, par clé. */
	private final Map<String, String> commands = new LinkedHashMap<>();
	private boolean applied;
	private CompletableFuture<Contents> job;
	private boolean watching;
	private int ticks;

	/**
	 * @param values {@code null} si le fichier n'a pas pu être lu
	 * @param file vrai si le fichier existe
	 * @param world vrai si le monde de ce serveur existe déjà
	 * @param elsewhere vrai si le serveur tourne sans que ce jeu l'ait lancé
	 */
	private record Contents(Map<String, String> values, boolean file, boolean world, boolean elsewhere, PropertyText problem) {
	}

	PropertyEditor(SavedServer server) {
		this.server = server;
	}

	// ---- Ce que montrent les écrans ----

	SavedServer server() {
		return server;
	}

	boolean ready() {
		return values != null;
	}

	/** Les réglages à montrer, rangés par catégorie. */
	List<Property> properties() {
		return properties;
	}

	/** La valeur du fichier, sinon celle que prendra le serveur ; {@code null} s'il la choisit lui-même. */
	String value(Property property) {
		return values.getOrDefault(property.key(), property.def());
	}

	/** Où ramener ce réglage ; {@code null} : le retirer du fichier. */
	String original(Property property) {
		return property.category() == Category.OTHER ? first.get(property.key()) : property.original();
	}

	boolean isOriginal(Property property) {
		String original = original(property);
		String value = value(property);
		return original == null ? !values.containsKey(property.key()) : value != null && original.equals(property.plain(value));
	}

	/** Vrai si ce réglage ne sert plus à rien : il ne compte qu'à la création d'un monde, et celui du serveur existe. */
	boolean tooLate(Property property) {
		return property.traits().creation() && world;
	}

	/** Vrai si changer ce réglage n'aurait aucun effet sur ce serveur. */
	boolean useless(Property property) {
		return tooLate(property) || !property.existsIn(server.gameVersion());
	}

	/** Vrai si sa valeur sera refusée par le serveur, ou peut gêner les amis. */
	boolean worrying(Property property) {
		String value = value(property);
		return value != null && !useless(property) && (!property.accepts(value) || property.risky(value));
	}

	boolean hasFile() {
		return file;
	}

	Path path() {
		return SettingsFile.of(server.directory()).path();
	}

	PropertyText problem() {
		return problem;
	}

	boolean running() {
		return run() != null || elsewhere;
	}

	/** Vrai si le serveur en marche peut prendre un changement tout de suite. */
	boolean applicable() {
		return !commands.isEmpty();
	}

	boolean applied() {
		return applied;
	}

	/** Le serveur prêt à recevoir des commandes, ou {@code null}. */
	RunningServer console() {
		RunningServer run = run();
		return run != null && run.phase() == Phase.READY ? run : null;
	}

	private RunningServer run() {
		RunningServer run = LocalServers.runOf(server);
		return run != null && run.alive() ? run : null;
	}

	/** Change dès que quelque chose de visible change. */
	Object state() {
		return Arrays.asList(server, values, file, world, problem, running(), console() != null, List.copyOf(commands.values()), applied);
	}

	// ---- Les changements ----

	/** @param value acceptée par ce réglage ; {@code null} pour retirer la clé */
	void set(Property property, String value) {
		String key = property.key();
		if (values == null || Objects.equals(values.get(key), value)) return;
		Map<String, String> now = new LinkedHashMap<>(values);
		if (value == null) now.remove(key);
		else now.put(key, value);
		show(now);
		problem = null;
		applied = false;
		String command = value == null ? null : property.command(value);
		if (command != null && run() != null) commands.put(key, command);
		Map<String, String> change = new HashMap<>();
		change.put(key, value);
		launch(change);
	}

	/** Envoie au serveur en marche ce qu'une commande peut changer tout de suite. */
	void apply() {
		RunningServer run = console();
		if (run == null) return;
		commands.forEach((key, command) -> {
			if (key.equals("difficulty")) sendEverywhere(run, command);
			else run.send(command);
		});
		commands.clear();
		applied = true;
	}

	void sendRule(String rule, boolean yes) {
		RunningServer run = console();
		if (run != null) sendEverywhere(run, "gamerule " + rule + " " + yes);
	}

	/** Les serveurs à plugins gardent la difficulté et les règles du jeu dimension par dimension, les autres une seule fois pour tout le serveur. */
	private void sendEverywhere(RunningServer run, String command) {
		run.send(command);
		if (server.kind().plugins()) OTHER_DIMENSIONS.forEach(dimension -> run.send("execute in minecraft:" + dimension + " run " + command));
	}

	// ---- Le fichier ----

	/** Relit tout : la fiche du serveur et son fichier ont pu changer entre deux écrans. */
	void refresh() {
		SavedServer known = LocalServers.book().get(server.id());
		if (known != null) server = known;
		launch(Map.of());
	}

	/** Le joueur vient d'ouvrir le fichier dans un autre programme : il peut le changer à tout moment. */
	void watch() {
		watching = true;
	}

	private void show(Map<String, String> now) {
		values = now;
		if (first == null) first = now;
		properties = Property.of(server.gameVersion(), server.kind().plugins(), now);
	}

	private void launch(Map<String, String> changes) {
		SavedServer server = this.server;
		RunningServer run = run();
		CompletableFuture<Contents> before = job == null ? CompletableFuture.completedFuture(null) : job;
		job = before.handleAsync((done, failed) -> work(server, run, changes, done == null ? null : done.problem), PropertyEditor::run);
	}

	private static void run(Runnable task) {
		Thread.ofPlatform().daemon().name("portcraft-reglages").start(task);
	}

	private static Contents work(SavedServer server, RunningServer run, Map<String, String> changes, PropertyText problem) {
		SettingsFile settings = SettingsFile.of(server.directory());
		Path work = Sharing.directory();
		try {
			if (!changes.isEmpty()) settings.write(changes, () -> run != null && run.alive() || RunningServer.stillRunning(server, work));
		} catch (IOException e) {
			Sharing.LOGGER.warn("Réglages : changement non enregistré", e);
			problem = PropertyText.NOT_SAVED;
		}
		boolean elsewhere = run == null && RunningServer.stillRunning(server, work);
		try {
			ServerProperties properties = settings.read();
			Map<String, String> values = new LinkedHashMap<>();
			for (String key : properties.keys()) values.put(key, properties.get(key));
			return new Contents(values, Files.exists(settings.path()), hasWorld(server.directory(), values.getOrDefault("level-name", DEFAULT_WORLD)),
					elsewhere, problem);
		} catch (IOException e) {
			Sharing.LOGGER.warn("Réglages : fichier illisible", e);
			return new Contents(null, true, false, elsewhere, PropertyText.NOT_READ);
		}
	}

	private static boolean hasWorld(Path directory, String name) {
		try {
			return Files.exists(directory.resolve(name).resolve("level.dat"));
		} catch (InvalidPathException e) {
			return false;
		}
	}

	private void take() {
		Contents now = job.join();
		job = null;
		file = now.file;
		elsewhere = now.elsewhere;
		if (now.problem != null) problem = now.problem;
		if (now.values == null) return;
		if (problem == PropertyText.NOT_READ) problem = null;
		world = now.world;
		show(now.values);
	}

	/** À chaque tick de l'écran affiché. */
	void tick() {
		if (job != null && job.isDone()) take();
		if (run() == null) {
			// Au prochain démarrage, le serveur lira tout dans le fichier.
			commands.clear();
			applied = false;
		}
		if (job == null && (watching || running()) && ++ticks % REREAD_TICKS == 0) launch(Map.of());
	}
}
