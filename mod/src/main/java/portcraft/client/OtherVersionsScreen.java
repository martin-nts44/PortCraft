package portcraft.client;

import java.net.URI;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.Platform;
import portcraft.server.Modrinth.Installed;
import portcraft.server.OtherVersions;
import portcraft.server.Progress;
import portcraft.server.RunningServer;
import portcraft.server.SavedServer;
import portcraft.server.ServerException;
import portcraft.server.ServerException.Reason;
import portcraft.server.ServerKind;

/** Laisser entrer des amis qui jouent dans une autre version de Minecraft : ce que cela change, puis l'installer ou le retirer. */
final class OtherVersionsScreen extends ColumnScreen {
	private static final String PAGE = "https://viaversion.com";
	private static final int CELL = ServerScreen.CELL;

	/** La partie pendant laquelle ces outils ont changé : elle ne les a pas encore lus. */
	private static RunningServer outdated;

	/** {@code null} pour les mondes solo de ce jeu. */
	private final SavedServer server;
	private final ColumnScreen from;
	private CompletableFuture<Facts> facts;
	/** Ce qui reste à dire après une installation. */
	private Component news;
	/** Vrai si Windows a refusé de retirer des fichiers que le jeu emploie. */
	private boolean locked;
	private Object shown;

	/**
	 * Ce que disent les dossiers, lus hors du fil du jeu.
	 *
	 * @param content vrai si des mods ajoutent du contenu : rien ne le traduit
	 * @param others les mods qui partiraient avec ces outils, faute de pouvoir s'en passer
	 */
	private record Facts(boolean installed, boolean content, List<String> others) {
	}

	private record Outcome(Component news, boolean locked) {
	}

	private OtherVersionsScreen(ColumnScreen from, SavedServer server) {
		super(ServerText.OTHERS_TITLE.get(), from);
		this.from = from;
		this.server = server;
	}

	static OtherVersionsScreen ofServer(ColumnScreen from, SavedServer server) {
		return new OtherVersionsScreen(from, server);
	}

	/** Pour les mondes solo que le joueur ouvre à ses amis. Là où rien n'existe, l'écran montre une autre voie. */
	static OtherVersionsScreen ofSolo(ColumnScreen from) {
		return new OtherVersionsScreen(from, null);
	}

	/** Pourquoi un serveur de ce type ne peut pas le faire, ou {@code null} s'il le peut. */
	static ServerText unavailable(ServerKind kind, String brand, String gameVersion) {
		if (gameVersion == null) return ServerText.VERSION_UNKNOWN;
		if (OtherVersions.available(kind, brand, gameVersion)) return null;
		return switch (kind) {
			case VANILLA -> ServerText.OTHERS_NOT_VANILLA;
			case HYBRID -> ServerText.OTHERS_NOT_CONTENT;
			case MODS -> ServerText.OTHERS_NOT_MODS;
			case PLUGINS -> {
				String name = brand.toLowerCase(Locale.ROOT);
				yield name.contains("spigot") || name.contains("bukkit") ? ServerText.OTHERS_NOT_SPIGOT : ServerText.NOT_AVAILABLE;
			}
		};
	}

	private static Path mods() {
		return Platform.modsDirectory();
	}

	private static boolean loaded() {
		return Platform.isModLoaded("viafabric") && Platform.isModLoaded("viabackwards");
	}

	/** À chaque retour sur cet écran : les fichiers ont pu changer entre-temps. */
	@Override
	public void added() {
		facts = null;
	}

	private Facts look() {
		boolean content = false;
		try {
			// Le même contrôle que pour la fiche montrée aux amis : cet écran ne doit rien promettre qu'elle refuserait.
			content = server == null ? LocalGame.addsContent() : server.kind().mods() && LocalGame.addsContent(server);
		} catch (Exception | LinkageError e) {
			Sharing.LOGGER.warn("Autres versions : mods illisibles ({})", e.getClass().getSimpleName());
		}
		return server == null ? new Facts(OtherVersions.installedForSolo(mods()), content, OtherVersions.alsoRemovedForSolo(mods()))
				: new Facts(OtherVersions.installed(server), content, OtherVersions.alsoRemoved(server));
	}

	@Override
	protected void fill() {
		if (server == null && !OtherVersions.availableForSolo(Platform.gameVersion(), Platform.NEOFORGE)) {
			text(ServerText.OTHERS_WHAT.get());
			text(ServerText.OTHERS_NOT_SOLO.get().withStyle(ChatFormatting.YELLOW));
			button(SetupText.WITH_PLUGINS.get(), () -> go(NewServerScreen.forSurvival(from)));
			button(Text.BACK.get(), this::onClose);
			return;
		}
		if (facts == null) facts = LocalServers.later(this::look).exceptionally(e -> new Facts(false, false, List.of()));
		shown = state();
		// Une remarque après l'installation prend la place de cette phrase : les deux ne tiendraient pas sur un petit écran.
		if (news == null) text(ServerText.OTHERS_WHAT.get());
		text(ServerText.OTHERS_LIMITS.get().withStyle(ChatFormatting.YELLOW));
		text(ServerText.OTHERS_TOOLS.get((server == null || server.kind().mods() ? ServerText.OTHERS_NAMES_FABRIC : ServerText.OTHERS_NAMES).get().getString())
				.withStyle(ChatFormatting.GRAY));
		Facts known = facts.getNow(null);
		if (news != null) text(news);
		if (locked) text(ServerText.OTHERS_LOCKED.get().withStyle(ChatFormatting.RED));
		else text(known == null ? ServerText.WORKING_LOOKING.get() : status(known));
		Button page = button(ServerText.OTHERS_PAGE.get(), CELL, () -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(PAGE), true));
		page.setTooltip(Tooltip.create(Text.literal(PAGE)));
		row(action(known), page);
		button(Text.BACK.get(), this::onClose);
	}

	private Component status(Facts known) {
		if (known.content) return ServerText.OTHERS_NOT_CONTENT.get().withStyle(ChatFormatting.RED);
		boolean restart = server == null ? known.installed != loaded() : outdated != null && outdated == LocalServers.runOf(server) && outdated.alive();
		if (restart) return (server == null ? ServerText.OTHERS_RESTART_GAME : ServerText.OTHERS_RESTART_SERVER).get().withStyle(ChatFormatting.YELLOW);
		return known.installed ? ServerText.OTHERS_ON.get().withStyle(ChatFormatting.GREEN) : ServerText.OTHERS_OFF.get().withStyle(ChatFormatting.GRAY);
	}

	private Button action(Facts known) {
		if (locked) return button(ServerText.OPEN_FOLDER.get(), CELL, () -> Folders.open(mods()));
		if (known != null && known.installed) {
			MutableComponent question = ServerText.OTHERS_REMOVE_ASK.get();
			if (!known.others.isEmpty()) question.append(" ").append(ServerText.OTHERS_REMOVE_TOO.get(AddonText.clean(String.join(", ", known.others), 120)));
			Button remove = button(AddonText.REMOVE.get(), CELL, () -> ServerScreen.ask(this, ServerText.OTHERS_TITLE.get(), question, AddonText.REMOVE.get(), this::remove));
			if (running()) ServerScreen.disable(remove, ServerText.STOP_FIRST);
			return remove;
		}
		Button install = button(ServerText.OTHERS_INSTALL.get(), CELL, this::install);
		if (known == null) ServerScreen.disable(install, ServerText.WORKING_LOOKING);
		else if (known.content) ServerScreen.disable(install, ServerText.OTHERS_NOT_CONTENT);
		return install;
	}

	private boolean running() {
		RunningServer run = server == null ? null : LocalServers.runOf(server);
		return run != null && run.alive();
	}

	private void install() {
		work(progress -> {
			Installed done = server == null ? OtherVersions.installForSolo(mods(), Platform.gameVersion(), progress) : OtherVersions.install(server, progress);
			boolean plugins = server != null && server.kind().plugins();
			return new Outcome(done.missing().isEmpty() ? null : (plugins ? AddonText.MISSING_PLUGINS : AddonText.MISSING_MODS)
					.get(AddonText.clean(String.join(", ", done.missing()), 80)).withStyle(ChatFormatting.YELLOW), false);
		});
	}

	private void remove() {
		work(progress -> {
			try {
				if (server == null) OtherVersions.removeForSolo(mods());
				else OtherVersions.remove(server);
				return new Outcome(null, false);
			} catch (ServerException e) {
				if (server != null || e.reason() != Reason.FILES) throw e;
				return new Outcome(null, true);
			}
		});
	}

	private void work(JobScreen.Work<Outcome> work) {
		go(new JobScreen<>(this, ServerText.OTHERS_TITLE.get(), work, outcome -> {
			news = outcome.news;
			locked = outcome.locked;
			if (running()) outdated = LocalServers.runOf(server);
			go(this);
		}));
	}

	private Object state() {
		return Arrays.asList(facts != null && facts.isDone(), running());
	}

	@Override
	public void tick() {
		if (facts != null && !Objects.equals(shown, state())) rebuildWidgets();
	}
}
