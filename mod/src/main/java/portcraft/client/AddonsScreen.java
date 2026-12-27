package portcraft.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.server.Addons;
import portcraft.server.Addons.Addon;
import portcraft.server.LuckPerms;
import portcraft.server.Modrinth;
import portcraft.server.Modrinth.Installed;
import portcraft.server.Modrinth.Project;
import portcraft.server.Progress;
import portcraft.server.RunningServer;
import portcraft.server.RunningServer.Phase;
import portcraft.server.SavedServer;
import portcraft.server.ServerException;
import portcraft.server.ServerKind;

/** Les plugins ou les mods d'un serveur : en ajouter, en mettre de côté, en retirer. */
public final class AddonsScreen extends PagedScreen {
	private static final int MOST_ROWS = 8;
	/** Ce que prend un bouton de plus, écart compris, quand l'écran est serré. */
	private static final int ROW = 23;
	/** La plus petite hauteur que le jeu donne à un écran. */
	private static final int LEAST_HEIGHT = 240;

	private static final int NAME = 170;
	private static final int SIGN = 20;
	private static final int TOGGLE = 72;
	private static final int REMOVE = 58;
	/** Une phrase sur deux lignes, et le bouton qui va avec. */
	private static final int NOTE = 192;
	private static final int NOTE_BUTTON = 112;
	private static final int CELL = 152;
	private static final int NAMES_SHOWN = 4;

	/** La partie dont les fichiers ont changé depuis son démarrage : elle ne les a pas encore lus. */
	private static RunningServer outdated;

	private final boolean plugins;
	private SavedServer server;
	/** {@code null} tant que le dossier n'a pas été lu. */
	private Contents contents;
	private CompletableFuture<Contents> reading;
	/** Vrai pendant qu'un fichier est déplacé à la demande du joueur : un second clic viserait un fichier déjà parti. */
	private boolean changing;
	private ServerText problem;
	/** Les fichiers qui viennent d'arriver, par leur nom. */
	private final Set<String> fresh = new HashSet<>();
	/** Vrai si la fenêtre du jeu était au premier plan. */
	private boolean inFront = true;
	private Object shown;

	/**
	 * Ce que contient le dossier.
	 *
	 * @param unfair les plugins qui peuvent chasser les amis venus par le relais
	 * @param problem ce qui a échoué juste avant, ou {@code null}
	 */
	private record Contents(List<Addon> addons, boolean luckPerms, List<String> unfair, ServerText problem) {
	}

	/** Un changement dans le dossier, fait hors du fil du jeu. */
	private interface Change {
		void make() throws ServerException;
	}

	/** Le résultat d'un ajout, et ce que le joueur doit savoir. */
	private record Added(List<Path> files, List<Component> remarks) {
	}

	public AddonsScreen(Screen parent, SavedServer server, boolean plugins) {
		super((plugins ? AddonText.PLUGINS_OF : AddonText.MODS_OF).get(Text.safe(server.name())), parent);
		this.server = server;
		this.plugins = plugins;
	}

	boolean plugins() {
		return plugins;
	}

	private Path folder() {
		return plugins ? server.plugins() : server.mods();
	}

	/** Ce serveur, tel que le catalogue doit le voir : pour un hybride, la liste ouverte dit s'il faut des plugins ou des mods. */
	SavedServer server() {
		return plugins || !server.kind().plugins() ? server : new SavedServer(server.id(), server.name(), server.directory(), server.launch(),
				ServerKind.MODS, server.brand(), server.gameVersion(), server.memoryMb(), server.created());
	}

	/** Appelé par le jeu chaque fois que cet écran s'affiche, retour compris. Le dossier a pu changer entre-temps. */
	@Override
	public void added() {
		if (changing) return;
		problem = null;
		read();
	}

	@Override
	protected void fill() {
		SavedServer known = LocalServers.book().get(server.id());
		if (known != null) server = known;
		shown = state();

		int extras = 0;
		if (!plugins) {
			extras++;
			text(AddonText.MODS_NOTE.get().withStyle(ChatFormatting.GRAY));
		}
		if (contents == null) {
			text(problem == null ? ServerText.PICK_READING.get().withStyle(ChatFormatting.GRAY) : problem.get().withStyle(ChatFormatting.RED));
		} else {
			if (luckPermsRow()) extras++;
			Component news = problem == null ? news() : problem.get().withStyle(ChatFormatting.RED);
			if (news != null) {
				extras++;
				text(news);
			}
			list(rows(5 - extras, height));
		}
		serverRow();

		Button find = button((plugins ? AddonText.FIND_PLUGINS : AddonText.FIND_MODS).get(), CELL, () -> go(new CatalogScreen(this)));
		boolean gone = problem == ServerText.FOLDER_GONE;
		if (gone) ServerScreen.disable(find, ServerText.FOLDER_GONE);
		else if (server.gameVersion() == null) ServerScreen.disable(find, ServerText.VERSION_UNKNOWN);
		else find.setTooltip(Tooltip.create(AddonText.FIND_HELP.get()));
		Button add = button(AddonText.ADD_FILE.get(), CELL, () -> go(new PickScreen(this, AddonText.ADD_FILE.get(),
				(plugins ? AddonText.PICK_PLUGIN : AddonText.PICK_MOD).get(), false, file -> add(List.of(file)))));
		if (gone) ServerScreen.disable(add, ServerText.FOLDER_GONE);
		else add.setTooltip(Tooltip.create(AddonText.ADD_FILE_HELP.get()));
		row(find, add);
		row(button(ServerText.OPEN_FOLDER.get(), CELL, this::openFolder), button(Text.BACK.get(), CELL, this::onClose));
	}

	/** Combien de lignes montrer : le compte prévu pour la plus petite fenêtre, et davantage quand il y a la place. */
	static int rows(int least, int height) {
		return Math.max(least, Math.min(MOST_ROWS, least + (height - LEAST_HEIGHT) / ROW));
	}

	// ---- Les lignes ----

	/** LuckPerms à installer, ou son mode d'emploi. Faux s'il n'existe pas pour ce serveur, ou s'il se range avec les plugins. */
	private boolean luckPermsRow() {
		if (!plugins && server.kind().plugins()) return false;
		if (contents.luckPerms) {
			row(note(AddonText.LUCKPERMS_HERE.get().withStyle(ChatFormatting.GRAY)),
					button(AddonText.LUCKPERMS_USE.get(), NOTE_BUTTON, () -> go(new LuckPermsScreen(this, server))));
			return true;
		}
		if (!LuckPerms.available(server.kind(), server.brand(), server.gameVersion())) return false;
		Button install = button(AddonText.LUCKPERMS_INSTALL.get(), NOTE_BUTTON, () -> installLuckPerms(this));
		install.setTooltip(Tooltip.create(AddonText.LUCKPERMS_INSTALL_HELP.get()));
		row(note(AddonText.LUCKPERMS_OFFER.get()), install);
		return true;
	}

	/** Ce qui vient d'être ajouté, ou {@code null}. */
	private Component news() {
		List<String> names = contents.addons.stream().filter(this::isFresh).map(addon -> AddonText.clean(addon.name(), 24)).toList();
		if (names.isEmpty()) return null;
		String first = String.join(", ", names.subList(0, Math.min(NAMES_SHOWN, names.size())));
		return (names.size() <= NAMES_SHOWN ? AddonText.ADDED.get(first) : AddonText.ADDED_MORE.get(first, names.size() - NAMES_SHOWN))
				.withStyle(ChatFormatting.GREEN);
	}

	private void list(int perPage) {
		if (contents.addons.isEmpty()) text((plugins ? AddonText.NO_PLUGIN : AddonText.NO_MOD).get().withStyle(ChatFormatting.GRAY));
		List<Addon> addons = new ArrayList<>(contents.addons);
		// Les nouveaux d'abord : sinon il faudrait les chercher de page en page.
		addons.sort(Comparator.comparing(addon -> !isFresh(addon)));
		for (Addon addon : pageOf(addons, perPage)) line(addon);
		pageButtons(addons, perPage);
	}

	private void line(Addon addon) {
		String name = AddonText.clean(addon.name(), 40);
		boolean unfair = addon.enabled() && contents.unfair.stream().anyMatch(other -> plain(other).equals(plain(addon.id())));
		boolean twice = addon.enabled() && contents.addons.stream()
				.anyMatch(other -> other.enabled() && !other.file().equals(addon.file()) && other.id().equalsIgnoreCase(addon.id()));

		ChatFormatting color = !addon.enabled() ? ChatFormatting.GRAY : unfair || twice ? ChatFormatting.YELLOW
				: isFresh(addon) ? ChatFormatting.GREEN : ChatFormatting.WHITE;
		int room = unfair || twice ? NAME - SIGN - 4 : NAME;
		String version = " " + AddonText.clean(addon.version(), 20);
		Cell label = label(Text.literal(shorten(name, room - font.width(version))).withStyle(color).append(Text.literal(version)
				.withStyle(addon.enabled() ? ChatFormatting.GRAY : ChatFormatting.DARK_GRAY)), room);
		label.widget().setTooltip(Tooltip.create(details(addon, name)));

		Button toggle = button((addon.enabled() ? AddonText.DISABLE : AddonText.ENABLE).get(), TOGGLE, () -> toggle(addon));
		toggle.setTooltip(Tooltip.create((addon.enabled() ? AddonText.DISABLE_HELP : AddonText.ENABLE_HELP).get()));
		Button remove = button(AddonText.REMOVE.get(), REMOVE, () -> askRemove(addon, name));
		// Windows interdit de déplacer un fichier que le serveur a ouvert. Un fichier mis de côté, lui, ne l'est jamais.
		if (addon.enabled() && running()) {
			for (Button button : List.of(toggle, remove)) {
				button.active = false;
				button.setTooltip(Tooltip.create(AddonText.LOCKED.get()));
			}
		}
		if (unfair) row(label, sign(AddonText.RELAY_SIGN.get(name), AddonText.RELAY_TITLE.get(name), AddonText.RELAY_WHY.get(name), AddonText.RELAY_FIX.get()), toggle, remove);
		else if (twice) row(label, sign(AddonText.TWICE_SIGN.get(name), AddonText.TWICE_TITLE.get(name), AddonText.TWICE_WHY.get()), toggle, remove);
		else row(label, toggle, remove);
	}

	/** C'est le nom qui raccourcit, pas la version : l'infobulle le donne en entier. */
	private String shorten(String name, int room) {
		return font.width(name) <= room ? name : font.plainSubstrByWidth(name, room - font.width("...")).strip() + "...";
	}

	private static Component details(Addon addon, String name) {
		StringBuilder text = new StringBuilder(name).append(' ').append(addon.version()).append('\n');
		if (!addon.author().isEmpty()) text.append(AddonText.BY.get(addon.author()).getString()).append('\n');
		return Text.literal(text + AddonText.FILE.get(AddonText.clean(addon.file().getFileName().toString(), 60)).getString());
	}

	/** Un petit bouton qui signale un souci et l'explique. */
	private Button sign(Component brief, Component title, Component... explanation) {
		Button sign = button(Text.literal("!").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD), SIGN,
				() -> go(new AddonNoteScreen(this, title, List.of(explanation))));
		sign.setTooltip(Tooltip.create(brief));
		return sign;
	}

	private void serverRow() {
		RunningServer run = LocalServers.runOf(server);
		if (run == null) return;
		if (run.phase() == Phase.FAILED) {
			text(ServerText.of(run.failure().reason()).get().withStyle(ChatFormatting.RED));
			return;
		}
		if (!run.alive()) return;
		boolean playing = LocalServers.playing(minecraft);
		Button restart = button(AddonText.RESTART.get(), NOTE_BUTTON, this::askRestart);
		restart.active = run.phase() == Phase.READY && !playing;
		restart.setTooltip(Tooltip.create((restart.active ? AddonText.RESTART_HELP : playing ? AddonText.RESTART_PLAYING : AddonText.RESTART_WAIT).get()));
		row(note(run == outdated ? AddonText.OUTDATED.get().withStyle(ChatFormatting.YELLOW) : AddonText.RUNNING.get().withStyle(ChatFormatting.GRAY)), restart);
	}

	private Cell note(Component text) {
		return new Cell(new MultiLineTextWidget(text, font).setMaxWidth(NOTE).setMaxRows(2), NOTE);
	}

	// ---- Les actions ----

	/** Pendant que le serveur tourne, on ne peut qu'activer : il faudra alors le redémarrer. */
	private void toggle(Addon addon) {
		markOutdated();
		change(() -> Addons.enable(addon, !addon.enabled()));
	}

	private void askRemove(Addon addon, String name) {
		ServerScreen.ask(this, AddonText.REMOVE_ASK.get(name), AddonText.REMOVE_ASK_HELP.get(), AddonText.REMOVE.get(), () -> change(() -> Addons.remove(addon)));
	}

	/** L'écran de démarrage attend que le monde soit enregistré, puis relance le serveur. */
	private void askRestart() {
		ServerScreen.ask(this, AddonText.RESTART_ASK.get(), AddonText.RESTART_ASK_HELP.get(), AddonText.RESTART.get(), () -> {
			fresh.clear();
			LocalServers.stop();
			go(new StartScreen(this, server.id()));
		});
	}

	/** Un ou plusieurs fichiers choisis ou déposés par le joueur. */
	private void add(List<Path> jars) {
		SavedServer server = this.server;
		Path folder = folder();
		go(new JobScreen<>(this, AddonText.ADDING.get(), progress -> isThere(server) ? copy(jars, folder, progress) : null, added -> show(added, this)));
	}

	private Added copy(List<Path> jars, Path folder, Progress progress) throws ServerException {
		List<Path> files = new ArrayList<>();
		List<Component> refused = new ArrayList<>();
		for (Path jar : jars) {
			progress.check();
			// La racine d'un disque n'a pas de nom.
			String name = String.valueOf(jar.getFileName());
			progress.at(Progress.Step.COPYING, name);
			try {
				files.add(Addons.add(jar, folder, plugins).file());
			} catch (ServerException e) {
				// Seul, il n'y a rien d'autre à faire : l'écran d'avancement explique l'échec.
				if (jars.size() == 1) throw e;
				refused.add(AddonText.NOT_ADDED.get(AddonText.clean(name, 40), failed(e).get().getString()).withStyle(ChatFormatting.YELLOW));
			}
		}
		return new Added(files, refused);
	}

	/** Un ou plusieurs fichiers déposés sur la fenêtre du jeu. */
	@Override
	public void onFilesDrop(List<Path> files) {
		if (!files.isEmpty()) add(List.copyOf(files));
	}

	void installLuckPerms(Screen from) {
		SavedServer server = this.server;
		install(from, "LuckPerms", progress -> LuckPerms.install(server, progress), new LuckPermsScreen(this, server));
	}

	void install(Screen from, Project project) {
		SavedServer server = server();
		install(from, AddonText.clean(project.title(), 40), progress -> Modrinth.install(project.id(), server, progress), this);
	}

	private void install(Screen from, String name, JobScreen.Work<Installed> work, Screen next) {
		Path folder = folder();
		SavedServer server = this.server;
		String version = server.gameVersion();
		Set<String> before = new HashSet<>();
		if (contents != null) for (Addon addon : contents.addons) before.add(nameOf(addon.file()));
		go(new JobScreen<>(from, AddonText.INSTALLING.get(name), progress -> {
			if (!isThere(server)) return null;
			Installed done = work.run(progress);
			List<Path> files = done.files().stream().filter(file -> !before.contains(nameOf(file))).toList();
			List<Component> remarks = new ArrayList<>();
			if (files.isEmpty()) remarks.add(AddonText.UP_TO_DATE.get(name));
			if (!done.missing().isEmpty()) {
				remarks.add((plugins ? AddonText.MISSING_PLUGINS : AddonText.MISSING_MODS).get(AddonText.clean(String.join(", ", done.missing()), 80))
						.withStyle(ChatFormatting.YELLOW));
			}
			if (!done.declared()) {
				remarks.add((plugins ? AddonText.NOT_DECLARED_PLUGIN : AddonText.NOT_DECLARED_MOD).get(version).withStyle(ChatFormatting.YELLOW));
			}
			if (!done.stable()) remarks.add(AddonText.NOT_STABLE.get());
			if (plugins && !files.isEmpty() && Modrinth.unfairToGuests(folder).stream().anyMatch(other -> plain(other).equals(plain(name)))) {
				remarks.add(AddonText.RELAY_WHY.get(name).withStyle(ChatFormatting.YELLOW));
				remarks.add(AddonText.RELAY_FIX.get());
			}
			return new Added(files, remarks);
		}, added -> show(added, next)));
	}

	/**
	 * Un ajout est fini. Les remarques, s'il y en a, se lisent d'abord.
	 *
	 * @param added {@code null} si le dossier du serveur a disparu : cet écran le relit et l'explique lui-même
	 */
	private void show(Added added, Screen next) {
		if (added == null) {
			go(this);
			return;
		}
		problem = null;
		fresh.clear();
		for (Path file : added.files) fresh.add(nameOf(file));
		if (!added.files.isEmpty()) markOutdated();
		firstPage();
		go(added.remarks.isEmpty() ? next : new AddonNoteScreen(next, AddonText.REMARKS.get(), added.remarks));
	}

	private void openFolder() {
		SavedServer server = this.server;
		Path folder = folder();
		LocalServers.later(() -> {
			try {
				return isThere(server) ? Files.createDirectories(folder) : null;
			} catch (IOException e) {
				throw new CompletionException(e);
			}
		}).whenCompleteAsync((ready, failure) -> {
			if (failure == null) {
				if (ready != null) Folders.open(ready);
				// Le disque du serveur vient peut-être d'être débranché, ou rebranché.
				read();
				return;
			}
			Sharing.LOGGER.warn("Plugins : dossier introuvable", failure);
			problem = ServerText.FILES;
			rebuildWidgets();
		}, minecraft);
	}

	// ---- Le dossier ----

	/** Faux si le dossier du serveur a été effacé, déplacé, ou se trouve sur un disque débranché : y écrire le recréerait, vide. Lit le disque. */
	private static boolean isThere(SavedServer server) {
		return Files.isDirectory(server.directory());
	}

	/** Ce projet est-il déjà là ? Modrinth et les fichiers n'écrivent pas toujours le même nom : on compare les plus parlants. */
	boolean has(Project project) {
		if (contents == null) return false;
		Set<String> names = new HashSet<>(List.of(plain(project.slug()), plain(project.title())));
		return contents.addons.stream().anyMatch(addon -> names.contains(plain(addon.id())) || names.contains(plain(addon.name()))
				|| names.contains(plain(nameOf(addon.file()).replaceFirst("[-_ ]v?\\d.*", ""))));
	}

	private static String plain(String name) {
		return name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
	}

	private static String nameOf(Path file) {
		return file.getFileName().toString();
	}

	private boolean isFresh(Addon addon) {
		return fresh.contains(nameOf(addon.file()));
	}

	/** Vrai si ce serveur tourne : les fichiers qu'il utilise ne peuvent alors être ni déplacés ni remplacés. */
	boolean running() {
		RunningServer run = LocalServers.runOf(server);
		return run != null && run.alive();
	}

	private void markOutdated() {
		if (running()) outdated = LocalServers.runOf(server);
	}

	/** Vrai si ce serveur est prêt et a déjà lu les fichiers tels qu'ils sont. */
	static boolean upToDate(SavedServer server) {
		RunningServer run = LocalServers.runOf(server);
		return run != null && run.phase() == Phase.READY && run != outdated;
	}

	private void change(Change change) {
		if (changing) return;
		changing = true;
		problem = null;
		fresh.clear();
		look(change);
	}

	private void read() {
		look(() -> { });
	}

	/** Fait un changement puis relit le dossier, après la lecture en cours s'il y en a une. */
	private void look(Change change) {
		CompletableFuture<Contents> before = reading;
		SavedServer server = this.server;
		Path folder = folder();
		reading = LocalServers.later(() -> {
			if (before != null) before.exceptionally(failure -> null).join();
			return look(change, server, folder);
		});
	}

	private Contents look(Change change, SavedServer server, Path folder) {
		if (!isThere(server)) return new Contents(null, false, List.of(), ServerText.FOLDER_GONE);
		ServerText problem = null;
		try {
			change.make();
		} catch (ServerException e) {
			problem = failed(e);
		}
		try {
			return new Contents(Addons.list(folder), LuckPerms.installed(server), plugins ? Modrinth.unfairToGuests(folder) : List.of(), problem);
		} catch (ServerException e) {
			return new Contents(null, false, List.of(), failed(e));
		}
	}

	private static ServerText failed(ServerException e) {
		Sharing.LOGGER.warn("Plugins : échec {}", e.reason(), e);
		return ServerText.of(e.reason());
	}

	/** Le dossier vient d'être lu. */
	private void take() {
		Contents before = contents;
		ServerText trouble = problem;
		CompletableFuture<Contents> done = reading;
		reading = null;
		changing = false;
		try {
			Contents now = done.join();
			contents = now.addons == null ? null : new Contents(now.addons, now.luckPerms, now.unfair, null);
			if (now.problem != null) problem = now.problem;
			else if (before == null) problem = null;
		} catch (CompletionException e) {
			Sharing.LOGGER.warn("Plugins : échec imprévu", e.getCause());
			problem = ServerText.FILES;
		}
		if (!Objects.equals(before, contents) || trouble != problem) rebuildWidgets();
	}

	private Object state() {
		RunningServer run = LocalServers.runOf(server);
		return Arrays.asList(run == null ? null : run.phase(), running(), run != null && run == outdated, LocalServers.playing(minecraft));
	}

	@Override
	public void tick() {
		// Le joueur revient de l'explorateur, où il a pu ajouter ou effacer un fichier.
		boolean now = minecraft.isWindowActive();
		if (now && !inFront && reading == null) read();
		inFront = now;
		if (reading != null && reading.isDone()) take();
		if (!Objects.equals(shown, state())) rebuildWidgets();
	}
}
