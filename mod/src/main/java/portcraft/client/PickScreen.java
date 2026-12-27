package portcraft.client;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Choisir un fichier ou un dossier sans quitter le jeu : descendre de dossier en dossier, coller un chemin,
 * ou déposer le fichier sur la fenêtre. La boîte du système, elle, figerait le jeu et n'existe pas partout.
 */
final class PickScreen extends PagedScreen {
	private static final int PER_PAGE = 4;
	private static final int ENTRY = 308;
	private static final int MAX_ENTRIES = 2_000;
	private static final int MAX_NAME = 48;

	/** Le dernier dossier visité, gardé tant que le jeu est ouvert. */
	private static Path last;

	private final Component help;
	private final boolean folders;
	private final Consumer<Path> choice;
	private String typed = "";
	private boolean badPath;
	/** {@code null} : la liste des disques et des dossiers habituels. */
	private Path place = last;
	private CompletableFuture<List<Entry>> listing;
	private boolean shown;
	/** Ce que le joueur vient de coller ou de déposer, le temps de savoir ce que c'est. */
	private CompletableFuture<Kind> opening;
	private Path openingPath;

	private enum Kind { FOLDER, FILE, NOTHING }

	private record Entry(Path path, String name, boolean folder) {
	}

	/**
	 * @param folders vrai si un dossier convient aussi, et pas seulement un fichier .jar
	 * @param choice appelé avec le chemin choisi ; à lui d'ouvrir l'écran suivant
	 */
	PickScreen(Screen parent, Component title, Component help, boolean folders, Consumer<Path> choice) {
		super(title, parent);
		this.help = help;
		this.folders = folders;
		this.choice = choice;
	}

	@Override
	protected void fill() {
		if (listing == null) list();
		text(badPath ? ServerText.PICK_BAD_PATH.get().withStyle(ChatFormatting.RED) : help);
		EditBox field = field(ServerText.PICK_PATH.get(), 232, 1024);
		field.setHint(ServerText.PICK_PATH.get());
		field.setValue(typed);
		field.setResponder(value -> typed = value);
		row(field, button(ServerText.PICK_OPEN.get(), 72, this::useTyped));
		text(place == null ? ServerText.PICK_PLACES.get() : Component.literal(endOf(place.toString())).withStyle(ChatFormatting.GRAY));

		shown = listing.isDone();
		if (!shown) {
			text(ServerText.PICK_READING.get().withStyle(ChatFormatting.GRAY));
		} else {
			List<Entry> entries = listing.join();
			if (entries.isEmpty()) text(ServerText.PICK_EMPTY.get().withStyle(ChatFormatting.GRAY));
			for (Entry entry : pageOf(entries, PER_PAGE)) {
				Component label = Component.literal(shorten(entry.name, MAX_NAME)).withStyle(entry.folder ? ChatFormatting.WHITE : ChatFormatting.AQUA);
				row(button(label, ENTRY, () -> { if (entry.folder) visit(entry.path); else choice.accept(entry.path); }));
			}
			pageButtons(entries, PER_PAGE);
		}

		var up = button(ServerText.PICK_UP.get(), HALF, () -> visit(place.getParent()));
		up.active = place != null;
		var here = button(ServerText.PICK_THIS_FOLDER.get(), HALF, () -> choice.accept(place));
		here.active = place != null;
		var back = button(Text.CANCEL.get(), HALF, this::onClose);
		if (folders) row(up, here, back);
		else row(up, back);
	}

	private static String shorten(String text, int most) {
		String clean = text.replaceAll("[\\p{C}§]", "");
		return clean.length() <= most ? clean : "..." + clean.substring(clean.length() - most + 3);
	}

	/** La fin d'un chemin, sur une seule ligne : c'est elle qui dit où l'on est. */
	private String endOf(String path) {
		String clean = path.replaceAll("[\\p{C}§]", "");
		int room = Math.min(320, width - 20);
		if (font.width(clean) <= room) return clean;
		return "..." + font.plainSubstrByWidth(clean, room - font.width("..."), true);
	}

	private void useTyped() {
		// L'explorateur de Windows copie un chemin entre guillemets.
		String text = typed.strip().replaceAll("^\"|\"$", "");
		try {
			Path path = Path.of(text);
			badPath = text.isEmpty() || !path.isAbsolute();
			if (!badPath) open(path);
		} catch (InvalidPathException e) {
			badPath = true;
		}
		if (badPath) rebuildWidgets();
	}

	/** Hors du fil du jeu : un disque en veille met plusieurs secondes à répondre. */
	private void open(Path path) {
		opening = CompletableFuture.supplyAsync(() -> Files.isDirectory(path) ? Kind.FOLDER : Files.isRegularFile(path) ? Kind.FILE : Kind.NOTHING, PickScreen::run);
		openingPath = path;
	}

	private void opened() {
		Kind kind = opening.join();
		opening = null;
		badPath = kind == Kind.NOTHING;
		if (kind == Kind.FOLDER) visit(openingPath);
		else if (kind == Kind.FILE) choice.accept(openingPath);
		else rebuildWidgets();
	}

	private void visit(Path folder) {
		badPath = false;
		place = last = folder;
		list();
		rebuildWidgets();
	}

	private void list() {
		Path wanted = place;
		firstPage();
		listing = CompletableFuture.supplyAsync(() -> wanted == null ? places() : read(wanted), PickScreen::run).exceptionally(e -> {
			Sharing.LOGGER.warn("Choix d'un fichier : dossier illisible", e);
			return List.of();
		});
	}

	private static void run(Runnable task) {
		Thread.ofPlatform().daemon().name("portcraft-dossiers").start(task);
	}

	private static List<Entry> places() {
		List<Entry> all = new ArrayList<>();
		String home = System.getProperty("user.home", "/");
		for (String name : List.of("Downloads", "Téléchargements", "Desktop", "Bureau", "Documents", "")) {
			try {
				Path folder = Path.of(home, name);
				if (Files.isDirectory(folder)) all.add(new Entry(folder, name.isEmpty() ? home : name, true));
			} catch (InvalidPathException e) {
				// Sous Linux, un système réglé sans accents ne sait pas écrire « Téléchargements ».
			}
		}
		for (Path root : FileSystems.getDefault().getRootDirectories()) all.add(new Entry(root, root.toString(), true));
		return all;
	}

	private static List<Entry> read(Path folder) {
		List<Entry> all = new ArrayList<>();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
			for (Path file : files) {
				if (all.size() >= MAX_ENTRIES) break;
				String name = file.getFileName().toString();
				boolean directory = Files.isDirectory(file);
				if (name.startsWith(".") || name.startsWith("$") || !directory && !name.toLowerCase(Locale.ROOT).endsWith(".jar")) continue;
				all.add(new Entry(file, name, directory));
			}
		} catch (IOException | RuntimeException e) {
			// Dossier interdit ou disque retiré : la liste reste vide, et « Dossier parent » marche toujours.
		}
		all.sort(Comparator.comparing(Entry::folder).reversed().thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
		return all;
	}

	/** Un fichier ou un dossier déposé sur la fenêtre du jeu. */
	@Override
	public void onFilesDrop(List<Path> files) {
		if (!files.isEmpty()) open(files.get(0));
	}

	@Override
	public void tick() {
		if (opening != null && opening.isDone()) opened();
		else if (!shown && listing.isDone()) rebuildWidgets();
	}
}
