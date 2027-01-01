package portcraft.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import portcraft.Platform;
import portcraft.server.HostRights;
import portcraft.server.LuckPerms;
import portcraft.server.ModContent;
import portcraft.server.OtherVersions;
import portcraft.server.Pregeneration;
import portcraft.server.Pregeneration.Tool;
import portcraft.server.RunningServer;
import portcraft.server.RunningServer.Phase;
import portcraft.server.SavedServer;
import portcraft.server.Statistics;
import portcraft.server.Worlds;

/** Ce qui sert plus rarement sur un serveur : son nom, son dossier, des copies de son monde, les droits de l'hôte. */
final class ServerMoreScreen extends ColumnScreen {
	private static final int CELL = ServerScreen.CELL;
	private static final int RENAME = 72;
	private static final int MAX_PATH = 80;

	private final ServerScreen card;
	private final String id;
	/** Le nom en train d'être tapé. {@code null} s'il n'a pas été touché. */
	private String name;
	/** Ce qui vient d'être fait. */
	private Component news;
	private EnterField field;
	/** Vrai si le joueur était en train de taper quand l'écran a changé. */
	private boolean typing;
	private CompletableFuture<Facts> facts;
	/** Où en était le serveur quand son dossier a été lu : un premier lancement crée son monde. */
	private Phase factsAt;
	private Object shown;

	/** Ce que dit le dossier du serveur, lu hors du fil du jeu. */
	private record Facts(boolean folder, boolean luckPerms, boolean world, boolean statistics, boolean otherVersions, Tool map) {
		static Facts of(SavedServer server) {
			boolean statistics;
			try {
				statistics = Statistics.sent(server);
			} catch (IOException e) {
				statistics = true;
			}
			return new Facts(Files.isDirectory(server.directory()), LuckPerms.installed(server), Worlds.hasWorld(server), statistics, OtherVersions.installed(server),
					Pregeneration.tool(server));
		}
	}

	ServerMoreScreen(ServerScreen card, String serverId) {
		super(ServerText.MORE_TITLE.get(), card);
		this.card = card;
		id = serverId;
	}

	private SavedServer server() {
		return LocalServers.book().get(id);
	}

	/** À chaque retour sur cet écran : LuckPerms a pu être installé entre-temps. */
	@Override
	public void added() {
		facts = null;
	}

	@Override
	protected void fill() {
		SavedServer server = server();
		if (server != null && (facts == null || factsAt != ServerScreen.phaseOf(server))) {
			factsAt = ServerScreen.phaseOf(server);
			facts = LocalServers.later(() -> Facts.of(server)).exceptionally(e -> new Facts(true, false, false, true, false, null));
		}
		shown = state();
		if (server == null) {
			button(Text.BACK.get(), this::onClose);
		} else {
			Facts known = facts.getNow(null);
			if (news != null) text(news);
			nameRow(server);
			RunningServer run = LocalServers.runOf(server);
			boolean stopped = run == null || !run.alive();

			Button remove = button(ServerText.REMOVE.get().withStyle(ChatFormatting.RED), CELL, () -> remove(server));
			if (!stopped) ServerScreen.disable(remove, ServerText.STOP_FIRST);
			row(button(ServerText.OPEN_FOLDER.get(), CELL, () -> openFolder(server.directory())), remove);

			Button backUp = button(ServerText.BACK_UP.get(), CELL, () -> backUp(server));
			backUp.setTooltip(Tooltip.create(ServerText.BACK_UP_HELP.get(Worlds.KEPT)));
			Button toSolo = button(ServerText.TO_SOLO.get(), CELL, () -> prepareSolo(server));
			toSolo.setTooltip(Tooltip.create(ServerText.TO_SOLO_HELP.get()));
			ServerText why = !stopped ? ServerText.STOP_FIRST : known == null ? ServerText.WORKING_LOOKING
					// Un disque débranché n'est pas un serveur sans monde.
					: !known.folder ? ServerText.FOLDER_GONE : known.world ? null : ServerText.NO_WORLD_YET;
			if (why != null) {
				ServerScreen.disable(backUp, why);
				ServerScreen.disable(toSolo, why);
			}
			row(backUp, toSolo);
			row(luckPermsButton(server, known), rightsButton(run));
			if (server.kind().plugins()) {
				row(otherVersionsButton(server, known), statisticsButton(server, known, stopped));
				row(mapButton(server, known, run), button(Text.BACK.get(), CELL, this::onClose));
			} else {
				row(otherVersionsButton(server, known), mapButton(server, known, run));
				button(Text.BACK.get(), this::onClose);
			}
		}
	}

	private Button mapButton(SavedServer server, Facts known, RunningServer run) {
		Button map = button(MapText.TITLE.get(), CELL, () -> go(new MapScreen(this, server, known.map)));
		if (known == null) {
			ServerScreen.disable(map, ServerText.WORKING_LOOKING);
		} else if (known.map == null) {
			map.active = false;
			map.setTooltip(Tooltip.create((server.kind().mods() ? MapText.SERVER_WITHOUT : MapText.SERVER_WITHOUT_PLUGIN).get()));
		} else if (run == null || run.phase() != Phase.READY) {
			ServerScreen.disable(map, ServerText.START_FIRST);
		} else {
			map.setTooltip(Tooltip.create(MapText.BUTTON_HELP.get()));
		}
		return map;
	}

	private Button otherVersionsButton(SavedServer server, Facts known) {
		boolean installed = known != null && known.otherVersions;
		Button versions = button(ServerText.OTHERS.get((installed ? Text.YES : Text.NO).get().getString()), CELL,
				() -> go(OtherVersionsScreen.ofServer(this, server)));
		ServerText missing = OtherVersionsScreen.unavailable(server.kind(), server.brand(), server.gameVersion());
		if (missing != null && !installed) ServerScreen.disable(versions, missing);
		else versions.setTooltip(Tooltip.create(ServerText.OTHERS_HELP.get()));
		return versions;
	}

	private Button statisticsButton(SavedServer server, Facts known, boolean stopped) {
		boolean sent = known == null || known.statistics;
		Button statistics = button(ServerText.STATISTICS.get((sent ? Text.YES : Text.NO).get().getString()), CELL, () -> sendStatistics(server, !sent));
		if (!stopped) ServerScreen.disable(statistics, ServerText.STOP_FIRST);
		else if (known == null) ServerScreen.disable(statistics, ServerText.WORKING_LOOKING);
		else statistics.setTooltip(Tooltip.create(ServerText.STATISTICS_HELP.get()));
		return statistics;
	}

	private void sendStatistics(SavedServer server, boolean sent) {
		LocalServers.later(() -> {
			try {
				Statistics.send(server, sent);
				return true;
			} catch (IOException e) {
				Sharing.LOGGER.warn("Serveurs : réglage des statistiques non enregistré", e);
				return false;
			}
		}).thenAcceptAsync(done -> {
			facts = null;
			show(done ? null : ServerText.FILES.get().withStyle(ChatFormatting.RED));
		}, minecraft);
	}

	private void backUp(SavedServer server) {
		record Made(Path file, List<String> worlds) {
		}
		work(ServerText.BACK_UP, progress -> {
			List<String> worlds = Worlds.backedUp(server);
			return new Made(Worlds.backUp(server, progress), worlds);
		}, made -> ServerText.BACKED_UP.get(made.file.getFileName(), names(made.worlds), Worlds.KEPT));
	}

	private static String names(List<String> all) {
		String names = String.join(", ", all).replaceAll("[\\p{C}§]", "");
		return names.length() > MAX_PATH ? names.substring(0, MAX_PATH) + "..." : names;
	}

	// ---- Copier en monde solo ----

	/**
	 * Ce que le joueur doit savoir avant de copier.
	 *
	 * @param mods ceux du serveur que ce jeu n'a pas
	 * @param doubled voir {@link Worlds#doubled}
	 * @param left les mondes ajoutés par des plugins : le solo n'a pas de place pour eux
	 */
	private record Before(List<String> mods, List<String> doubled, List<String> left) {
	}

	private void prepareSolo(SavedServer server) {
		go(new JobScreen<>(this, ServerText.TO_SOLO.get(), progress -> new Before(
				server.kind().mods() ? ModContent.absent(server.mods(), Platform::isModLoaded, progress) : List.of(),
				Worlds.doubled(server), Worlds.otherWorlds(server)), before -> warnMods(server, before)));
	}

	private void warnMods(SavedServer server, Before before) {
		if (before.mods.isEmpty()) chooseNether(server, before);
		else go(new SetupNoticeScreen(this, ServerText.TO_SOLO.get(),
				List.of(ServerText.SOLO_WITHOUT_MODS.get(SetupText.list(before.mods)).withStyle(ChatFormatting.YELLOW)),
				new SetupNoticeScreen.Action(ServerText.SOLO_ANYWAY.get(), () -> chooseNether(server, before)),
				new SetupNoticeScreen.Action(Text.CANCEL.get(), () -> go(this))));
	}

	private void chooseNether(SavedServer server, Before before) {
		if (before.doubled.isEmpty()) copyToSolo(server, before, false);
		else go(new SetupNoticeScreen(this, ServerText.TWO_NETHERS.get(),
				List.of(ServerText.TWO_NETHERS_WHY.get(names(before.doubled)).withStyle(ChatFormatting.YELLOW)),
				new SetupNoticeScreen.Action(ServerText.NETHER_OF_SERVER.get(), () -> copyToSolo(server, before, false)),
				new SetupNoticeScreen.Action(ServerText.NETHER_LEFT.get(), () -> copyToSolo(server, before, true)),
				new SetupNoticeScreen.Action(Text.CANCEL.get(), () -> go(this))));
	}

	private void copyToSolo(SavedServer server, Before before, boolean unused) {
		Worlds.Host host = new Worlds.Host(minecraft.getUser().getName(), minecraft.getUser().getProfileId());
		Worlds.Solo solo = new Worlds.Solo(minecraft.getLevelSource().getBaseDir(), List.of(server.name(), ServerText.SOLO_NAME.get(server.name()).getString()),
				host, Worlds.dataVersion(SharedConstants.class.getResourceAsStream("/version.json")), unused);
		work(ServerText.TO_SOLO, progress -> Worlds.toSolo(server, solo, progress), save -> {
			String name = save.getFileName().toString();
			return before.left.isEmpty() ? ServerText.COPIED_TO_SOLO.get(name) : ServerText.COPIED_WITHOUT.get(name, names(before.left));
		});
	}

	private void nameRow(SavedServer server) {
		if (name == null) name = server.name();
		Button rename = button(ServerText.RENAME.get(), RENAME, () -> rename(server));
		int cursor = field == null ? name.length() : field.getCursorPosition();
		field = new EnterField(font, 2 * CELL - RENAME, 20, ServerText.NAME_FIELD.get(), () -> rename(server));
		field.setMaxLength(SavedServer.MAX_NAME);
		field.setValue(name);
		field.moveCursorTo(cursor, false);
		field.setResponder(value -> {
			name = value;
			rename.active = renames(server);
		});
		rename.active = renames(server);
		row(field, rename);
	}

	private String cleanName() {
		return name.replaceAll("[\\p{C}§]", "").strip();
	}

	private boolean renames(SavedServer server) {
		return !cleanName().isEmpty() && !cleanName().equals(server.name());
	}

	private void rename(SavedServer server) {
		if (!renames(server)) return;
		String chosen = cleanName();
		LocalServers.change(minecraft, server, now -> now.withName(chosen));
		name = null;
		show(ServerText.RENAMED.get().withStyle(ChatFormatting.GREEN));
	}

	private void openFolder(Path folder) {
		// Un disque débranché met du temps à répondre qu'il n'est plus là.
		LocalServers.later(() -> Files.isDirectory(folder)).thenAcceptAsync(there -> {
			if (there) Folders.open(folder);
			else show(ServerText.FOLDER_GONE.get().withStyle(ChatFormatting.RED));
		}, minecraft);
	}

	/** Le dossier du serveur reste où il est : seule la liste change. */
	private void remove(SavedServer server) {
		String path = server.directory().toString();
		if (path.length() > MAX_PATH) path = "..." + path.substring(path.length() - MAX_PATH);
		ServerScreen.ask(this, ServerText.REMOVE.get(), ServerText.REMOVE_ASK.get(server.name(), path), ServerText.REMOVE.get(), () -> {
			LocalServers.remove(minecraft, server);
			go(card.parent);
		});
	}

	/** L'installation se fait sur l'écran des plugins, ou sur celui des mods si le serveur ne prend que des mods. */
	private Button luckPermsButton(SavedServer server, Facts known) {
		if (known != null && known.luckPerms) return button(Text.literal("LuckPerms"), CELL, () -> go(new LuckPermsScreen(this, server)));
		Button install = button(ServerText.INSTALL_LUCKPERMS.get(), CELL, () -> go(new AddonsScreen(this, server, server.kind().plugins())));
		if (server.gameVersion() == null) ServerScreen.disable(install, ServerText.VERSION_UNKNOWN);
		else if (!LuckPerms.available(server.kind(), server.brand(), server.gameVersion())) ServerScreen.disable(install, ServerText.LUCKPERMS_NONE);
		else if (known == null) ServerScreen.disable(install, ServerText.WORKING_LOOKING);
		else install.setTooltip(Tooltip.create(ServerText.LUCKPERMS_HELP.get()));
		return install;
	}

	/** Jamais donnés sans ce clic sur un serveur que le joueur avait déjà. */
	private Button rightsButton(RunningServer run) {
		String player = minecraft.getUser().getName();
		Button rights = button(ServerText.ALL_RIGHTS.get(), CELL, () -> ServerScreen.ask(this, ServerText.ALL_RIGHTS.get(),
				ServerText.ALL_RIGHTS_ASK.get(player), ServerText.ALL_RIGHTS.get(), () -> {
					LocalServers.giveAllRights(minecraft);
					show(ServerText.ALL_RIGHTS_DONE.get().withStyle(ChatFormatting.GREEN));
				}));
		if (!HostRights.accepts(player)) ServerScreen.disable(rights, ServerText.ODD_NAME);
		else if (run == null || run.phase() != Phase.READY) ServerScreen.disable(rights, ServerText.START_FIRST);
		return rights;
	}

	/** Un travail long, puis retour ici avec son résultat. */
	private <T> void work(ServerText title, JobScreen.Work<T> work, Function<T, MutableComponent> done) {
		go(new JobScreen<>(this, title.get(), work, result -> {
			news = done.apply(result).withStyle(ChatFormatting.GREEN);
			go(this);
		}));
	}

	private void show(Component done) {
		news = done;
		if (Screens.current(minecraft) == this) refresh();
	}

	private void refresh() {
		typing = field != null && field.isFocused();
		rebuildWidgets();
	}

	@Override
	protected void setInitialFocus() {
		if (typing) setInitialFocus(field);
		else super.setInitialFocus();
		typing = false;
	}

	private Object state() {
		SavedServer server = server();
		RunningServer run = server == null ? null : LocalServers.runOf(server);
		return Arrays.asList(server, run == null ? null : run.phase(), run != null && run.alive(), facts != null && facts.isDone());
	}

	@Override
	public void tick() {
		if (server() == null) onClose();
		else if (!Objects.equals(shown, state())) refresh();
	}
}
