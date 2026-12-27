package portcraft.client;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.network.chat.Component;
import portcraft.Platform;
import portcraft.mods.DownloadWatch;
import portcraft.mods.DownloadWatch.Arrival;
import portcraft.mods.DownloadWatch.Place;
import portcraft.mods.Finding;
import portcraft.mods.ModPlan;
import portcraft.mods.ModSources.Source;
import portcraft.mods.ModSources.Way;
import portcraft.mods.SheetMod;
import portcraft.server.ServerException;

/**
 * Un mod que le joueur prend lui-même dans son navigateur : ouvre la bonne page, attend le fichier, le contrôle, et demande avant de
 * l'ajouter. Portcraft n'envoie jamais rien à CurseForge.
 */
final class ModFileScreen extends ColumnScreen {
	private static final int CELL = 152;
	/** Deux secondes : lire un dossier plus souvent ne servirait à rien. */
	private static final int LOOK_EVERY = 40;
	/** Une demi-seconde, en ticks : un double clic dans la liste des fichiers ne doit pas cliquer ici aussi. */
	private static final int DOUBLE_CLICK = 10;

	/** La liste des mods, où ramène « Retour ». */
	private final ColumnScreen list;
	private final Preparation preparation;
	private final Finding finding;
	private final Source source;
	/** {@code null} tant que la page n'a pas été ouverte : ce qui était déjà dans les Téléchargements ne compte pas. */
	private DownloadWatch watch;
	private CompletableFuture<DownloadWatch> opening;
	private CompletableFuture<List<Arrival>> looking;
	private int ticks;
	/** Le fichier que le joueur vient de choisir ou de déposer. */
	private CompletableFuture<Arrival> examining;
	private int examiningTicks;
	/** Les fichiers arrivés en même temps que {@link #found}, à montrer ensuite. */
	private final Deque<Arrival> arrived = new ArrayDeque<>();
	private Arrival found;
	/** La copie de {@link #accepted} dans le dossier de Portcraft. */
	private CompletableFuture<Kept> keeping;
	private Arrival accepted;
	private Component problem;

	/** @param name celui qui est écrit dans le fichier */
	private record Kept(Path file, String name) {
	}

	/** @param number parmi {@code count} mods à prendre à la main */
	ModFileScreen(ColumnScreen list, Preparation preparation, Finding finding, int number, int count) {
		super(count == 1 ? Text.literal(name(finding)) : ModText.BY_HAND_TITLE.get(name(finding), number, count), list);
		this.list = list;
		this.preparation = preparation;
		this.finding = finding;
		source = preparation.source(finding);
		watch = preparation.watch(finding);
		// Un fichier déjà arrivé doit être retrouvé tout de suite.
		if (watch != null) ticks = LOOK_EVERY - 1;
	}

	private static String name(Finding finding) {
		return AddonText.clean(FriendModsScreen.nameOf(finding), 32);
	}

	private SheetMod wanted() {
		return finding.host();
	}

	/** Le fichier attendu, ou la version si l'hôte n'a pas dit son nom. */
	private String wantedFile() {
		String file = AddonText.clean(wanted().file(), 60);
		return file.isEmpty() ? (name(finding) + " " + AddonText.clean(wanted().version(), 24)).strip() : file;
	}

	@Override
	protected void fill() {
		if (problem != null) text(problem);
		if (keeping != null || examining != null) {
			text(ServerText.PICK_READING.get().withStyle(ChatFormatting.GRAY));
			return;
		}
		if (found != null) {
			text(question());
			row(button(ModText.ADD.get(), CELL, this::keep), button(ModText.NOT_THIS_ONE.get(), CELL, () -> {
				found = null;
				rebuildWidgets();
			}));
			button(Text.BACK.get(), this::onClose);
			return;
		}
		if (source.browser()) {
			if (watch == null) {
				text((source.way() == Way.SEARCH ? ModText.ON_CURSEFORGE_SEARCH : ModText.ON_CURSEFORGE).get(wantedFile()));
				text(ModText.CHECK_ADDRESS.get().withStyle(ChatFormatting.YELLOW));
				text(ModText.UNDER_18.get().withStyle(ChatFormatting.GRAY));
			} else {
				text(ModText.WAITING.get());
				text(ModText.WANTED.get(wantedFile()).withStyle(ChatFormatting.GRAY));
			}
			Button open = button((watch == null ? ModText.OPEN_PAGE : ModText.OPEN_AGAIN).get(), this::open);
			open.active = opening == null;
		} else {
			text(ModText.NOWHERE.get());
			text(ModText.WANTED.get(wantedFile()).withStyle(ChatFormatting.GRAY));
		}
		Button choose = button(ModText.CHOOSE_FILE.get(), CELL, () -> go(new PickScreen(this, ModText.CHOOSE_FILE.get(), ModText.PICK_FILE.get(wantedFile()), false, file -> {
			go(this);
			examine(file);
		})));
		choose.setTooltip(Tooltip.create(ModText.CHOOSE_FILE_HELP.get()));
		Button skip = button(ModText.SKIP.get(), CELL, () -> preparation.skip(list, finding));
		skip.setTooltip(Tooltip.create((finding.blocking() ? ModText.SKIP_HELP : ModText.WHY_ADVISED).get()));
		row(choose, skip);
		button(Text.BACK.get(), this::onClose);
	}

	private Component question() {
		String file = AddonText.clean(found.file().getFileName().toString(), 60);
		return switch (found.place()) {
			case UNKNOWN -> ModText.FOUND_UNSURE.get(file);
			case OTHER -> ModText.FOUND_ELSEWHERE.get(file, AddonText.clean(found.site(), 40));
			case CURSEFORGE, MODRINTH -> found.trusted() ? ModText.FOUND.get(file, found.place() == Place.MODRINTH ? "Modrinth" : "CurseForge") : ModText.FOUND_NO_VERSION.get(file);
		};
	}

	/** Note ce qui est déjà là, puis ouvre la page : seul ce qui arrive ensuite sera regardé. */
	private void open() {
		problem = null;
		if (watch != null) {
			// Un fichier a pu arriver depuis la première fois : il doit encore compter comme nouveau.
			openPage();
			return;
		}
		opening = later(() -> DownloadWatch.mod(DownloadWatch.downloads(), wanted(), Platform.loader()));
		rebuildWidgets();
	}

	private void openPage() {
		ConfirmLinkScreen.confirmLinkNow(this, URI.create(source.page()), true);
	}

	private void examine(Path file) {
		problem = null;
		found = null;
		examiningTicks = 0;
		examining = later(() -> DownloadWatch.mod(file.toAbsolutePath().getParent(), wanted(), Platform.loader()).examine(file));
		rebuildWidgets();
	}

	/** Un fichier déposé sur la fenêtre du jeu. */
	@Override
	public void onFilesDrop(List<Path> files) {
		if (!files.isEmpty() && keeping == null && examining == null) examine(files.get(0));
	}

	private void keep() {
		Arrival chosen = accepted = found;
		found = null;
		// Le joueur vient de lire d'où vient ce fichier, ou qu'on ne le sait pas.
		keeping = later(() -> {
			Path file = DownloadWatch.keep(chosen, ModPlan.waiting(FriendMods.folder()), true);
			return new Kept(file, Preparation.realName(file));
		});
		rebuildWidgets();
	}

	private static <T> CompletableFuture<T> later(Callable<T> work) {
		return LocalServers.later(() -> {
			try {
				return work.call();
			} catch (Exception e) {
				throw new CompletionException(e);
			}
		});
	}

	/** Le résultat d'un travail fini, ou {@code null} après un échec, alors expliqué au joueur. */
	private <T> T take(CompletableFuture<T> done) {
		try {
			return done.join();
		} catch (CompletionException e) {
			ServerText why = e.getCause() instanceof ServerException known ? ServerText.of(known.reason()) : ServerText.FILES;
			Sharing.LOGGER.warn("Mods : échec avec un fichier du joueur ({})", why);
			problem = why.get().withStyle(ChatFormatting.RED);
			return null;
		}
	}

	@Override
	public void tick() {
		if (keeping != null) {
			if (!keeping.isDone()) return;
			Kept kept = take(keeping);
			keeping = null;
			if (kept != null) preparation.received(list, finding, accepted, kept.file, kept.name);
			else rebuildWidgets();
		} else if (opening != null && opening.isDone()) {
			watch = take(opening);
			opening = null;
			preparation.watching(finding, watch);
			// La page reste utile : le joueur pourra choisir le fichier lui-même.
			if (watch == null) problem = noDownloads();
			rebuildWidgets();
			openPage();
		} else if (examining != null) {
			if (++examiningTicks < DOUBLE_CLICK || !examining.isDone()) return;
			Arrival file = take(examining);
			examining = null;
			if (file != null && file.fits()) found = file;
			else if (problem == null) problem = wrongFile();
			rebuildWidgets();
		} else if (found == null && !arrived.isEmpty()) {
			offer();
		} else if (watch != null && found == null) {
			look();
		}
	}

	private void look() {
		if (looking == null) {
			if (++ticks % LOOK_EVERY == 0) looking = later(watch::look);
			return;
		}
		if (!looking.isDone()) return;
		List<Arrival> arrivals = take(looking);
		looking = null;
		if (arrivals == null) {
			// Dossier illisible : inutile d'insister, le joueur peut encore choisir le fichier.
			watch = null;
			problem = noDownloads();
			preparation.watching(finding, null);
			rebuildWidgets();
			return;
		}
		arrived.addAll(arrivals);
	}

	/** Le prochain fichier à proposer, ou pourquoi aucun de ceux qui viennent d'arriver ne convient. */
	private void offer() {
		while (found == null && !arrived.isEmpty()) {
			Arrival arrival = arrived.poll();
			if (!arrival.fits()) problem = wrongFile();
			else if (arrival.place() == Place.OTHER) problem = ModText.OTHER_SITE.get(AddonText.clean(arrival.site(), 40)).withStyle(ChatFormatting.RED);
			else {
				problem = null;
				found = arrival;
			}
		}
		rebuildWidgets();
	}

	private static Component noDownloads() {
		return ModText.NO_DOWNLOADS.get().withStyle(ChatFormatting.YELLOW);
	}

	private Component wrongFile() {
		return ModText.WRONG_FILE.get(wantedFile()).withStyle(ChatFormatting.RED);
	}
}
