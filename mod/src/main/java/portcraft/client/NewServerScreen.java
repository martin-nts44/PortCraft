package portcraft.client;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.storage.LevelSummary;
import portcraft.Platform;
import portcraft.core.Account;
import portcraft.server.Addition;
import portcraft.server.Found;
import portcraft.server.Installer;
import portcraft.server.Installer.Choice;
import portcraft.server.LuckPerms;
import portcraft.server.Memory;
import portcraft.server.ModContent;
import portcraft.server.ModCopy;
import portcraft.server.ModCopy.Candidate;
import portcraft.server.Modrinth.Installed;
import portcraft.server.Progress;
import portcraft.server.RunningServer;
import portcraft.server.SavedServer;
import portcraft.server.ServerBook;
import portcraft.server.ServerException;
import portcraft.server.ServerKind;
import portcraft.server.Setup;
import portcraft.server.Worlds;

/**
 * Créer un serveur, avec un monde neuf ou la copie d'une survie. Tout ce que le joueur a choisi reste ici : les écrans annexes y
 * reviennent, et un échec ne fait rien ressaisir.
 */
public final class NewServerScreen extends ColumnScreen {
	private static final int LINE = 260;
	private static final int NAME_LABEL = 36;

	/** Ce que Portcraft ajoute au serveur, si le joueur le veut. */
	enum Extra {
		LUCKPERMS(null), OTHER_VERSIONS(null), SKINS(Addition.OFFLINE_ACCOUNTS), HORIZONS(Addition.DISTANT_HORIZONS);

		private final Addition addition;

		Extra(Addition addition) {
			this.addition = addition;
		}
	}

	/**
	 * Le serveur choisi.
	 *
	 * @param choice celui à télécharger, ou {@code null} si {@code jar} est donné
	 * @param jar un fichier que le joueur a déjà
	 * @param gameVersion {@code null} si le fichier n'en dit rien
	 */
	record Type(Choice choice, Path jar, ServerKind kind, String brand, String gameVersion) {
		Type(Choice choice) {
			this(choice, null, choice.kind(), choice.brand(), Platform.gameVersion());
		}

		/** La version du serveur, ou celle du jeu si le fichier n'en dit rien. */
		String version() {
			return gameVersion == null ? Platform.gameVersion() : gameVersion;
		}
	}

	/** Portcraft n'installe pas de serveur Forge, et ceux des autres chargeurs refuseraient les mods de ce joueur. */
	private final List<Choice> choices = Installer.choices(Platform.gameVersion(), Platform.NEOFORGE).stream()
			.filter(choice -> !choice.kind().mods() || !Platform.loader().equals("forge")).toList();
	private final List<String> content = contentMods();
	/** Vrai si ces mods ajoutent quoi que ce soit que les amis doivent avoir, même un simple son. Lu hors du fil du jeu. Sans objet pour NeoForge. */
	private final CompletableFuture<Boolean> untranslatable = Platform.NEOFORGE ? CompletableFuture.completedFuture(false)
			: LocalServers.later(LocalGame::addsContent).exceptionally(e -> false);
	/** {@code null} tant que le joueur n'a rien tapé : le nom suit alors celui du monde. */
	private String name;
	/** {@code null} tant que le joueur doit choisir. */
	private Type type;
	/** Le fichier que le joueur vient de montrer, le temps de le reconnaître. */
	private Path file;
	private CompletableFuture<Found> reading;
	/** Pourquoi ce fichier ne convient pas, ou {@code null}. */
	private Component refusal;
	private boolean worldChosen;
	/** La survie à copier, ou {@code null} pour un monde neuf. */
	private Path world;
	private String worldName;
	private final Set<Extra> extras = usual();
	/** Zéro : la valeur conseillée pour le type choisi. */
	private int memory;
	/** {@code null} tant qu'ils ne sont pas triés. */
	private List<Candidate> mods;
	/** Quels fichiers apportent chaque contenu de {@link #content}. */
	private Map<String, Set<Path>> owners = Map.of();
	private final Set<Path> copied = new HashSet<>();
	/** Vrai dès que le joueur a accepté le contrat de Minecraft pour ce serveur : un nouvel essai ne le redemande pas. */
	private boolean agreed;

	/** @param fromWorld vrai pour partir d'une survie solo : il reste alors à choisir laquelle */
	public NewServerScreen(Screen parent, boolean fromWorld) {
		super(SetupText.TITLE.get(), parent);
		worldChosen = !fromWorld;
		// Avec des mods à contenu, chaque type a un gros défaut : ce choix-là revient au joueur.
		if (content.isEmpty() && best() != null) type = new Type(best());
	}

	/** Avec un fichier .jar de serveur que le joueur vient de montrer, où qu'il soit rangé : il sera copié dans un dossier à lui. */
	static NewServerScreen withFile(Screen parent, Path jar) {
		NewServerScreen setup = new NewServerScreen(parent, false);
		setup.read(jar);
		return setup;
	}

	/** Depuis « Héberger un monde » : ce que les plugins changent pour une survie, puis le choix de la survie. */
	static Screen forSurvival(ColumnScreen host) {
		String more = ServerText.size(Memory.realUse(Memory.now().suggested(ServerKind.PLUGINS)));
		return new SetupNoticeScreen(host, SetupText.WITH_PLUGINS.get(),
				List.of(SetupText.PLUGINS_WHAT.get(), SetupText.PLUGINS_COST.get(more).withStyle(ChatFormatting.YELLOW), SetupText.PLUGINS_SAFE.get()),
				new SetupNoticeScreen.Action(SetupText.CHOOSE_SURVIVAL.get(), () -> host.go(new NewServerScreen(host, true).worldPicker())),
				new SetupNoticeScreen.Action(Text.BACK.get(), () -> host.go(host)));
	}

	/**
	 * Les mods qui ajoutent des blocs, des objets ou des créatures, d'après ce que le jeu a vraiment chargé. Un serveur qui ne les a pas
	 * les efface du monde.
	 */
	static List<String> contentMods() {
		Set<String> names = new TreeSet<>();
		BuiltInRegistries.BLOCK.keySet().forEach(id -> names.add(id.getNamespace()));
		BuiltInRegistries.ITEM.keySet().forEach(id -> names.add(id.getNamespace()));
		BuiltInRegistries.ENTITY_TYPE.keySet().forEach(id -> names.add(id.getNamespace()));
		names.removeAll(Set.of("minecraft", "neoforge", "forge", "fabric", "c"));
		return List.copyOf(names);
	}

	/** Ce qui est coché d'avance. Jamais {@link Extra#SKINS} : couper la vérification des comptes est toujours le choix du joueur. */
	private static Set<Extra> usual() {
		Set<Extra> usual = EnumSet.of(Extra.LUCKPERMS);
		if (Platform.isModLoaded("distanthorizons")) usual.add(Extra.HORIZONS);
		return usual;
	}

	List<Choice> choices() {
		return choices;
	}

	/** Des plugins par défaut ; mais le type qui garde les mods du joueur, s'ils ajoutent du contenu. {@code null} si rien ne convient. */
	Choice best() {
		return choices.stream().filter(choice -> content.isEmpty() ? choice.kind().plugins() : choice.kind().mods()).findFirst().orElse(null);
	}

	void choose(Type type) {
		this.type = type;
		reading = null;
		refusal = null;
	}

	/** Reconnaît ce fichier hors du fil du jeu. S'il convient, il devient le type choisi. */
	void read(Path jar) {
		choose(null);
		file = jar;
		reading = LocalServers.later(() -> {
			try {
				return Setup.recognize(jar);
			} catch (ServerException e) {
				throw new CompletionException(e);
			}
		});
	}

	private void finishReading() {
		CompletableFuture<Found> done = reading;
		reading = null;
		try {
			Found found = done.join();
			String version = found.gameVersion();
			if (version == null || Setup.canJoin(Platform.gameVersion(), version)) choose(new Type(null, file, found.kind(), found.brand(), version));
			else refusal = SetupText.WRONG_VERSION.get(Text.safe(version), Platform.gameVersion());
		} catch (CompletionException e) {
			Sharing.LOGGER.warn("Serveurs : fichier refusé", e.getCause());
			refusal = SetupText.refused(e.getCause() instanceof ServerException known ? known.reason() : ServerException.Reason.FILES);
		}
	}

	@Override
	public void tick() {
		if (reading == null || !reading.isDone()) return;
		finishReading();
		rebuildWidgets();
	}

	private int memory() {
		return memory > 0 ? memory : Memory.now().suggested(type.kind());
	}

	/** Pourquoi cet ajout n'existe pas pour le type choisi, ou {@code null} s'il existe. */
	ServerText missing(Extra extra) {
		return switch (extra) {
			case LUCKPERMS -> LuckPerms.available(type.kind(), type.brand(), type.version()) ? null : ServerText.LUCKPERMS_NONE;
			// Rien ne traduit ce qu'ajoutent des mods, et un serveur à mods les reçoit.
			case OTHER_VERSIONS -> type.kind().mods() && (!content.isEmpty() || untranslatable.getNow(false)) ? ServerText.OTHERS_NOT_CONTENT
					: OtherVersionsScreen.unavailable(type.kind(), type.brand(), type.version());
			case SKINS, HORIZONS -> extra.addition.available(type.kind(), type.brand(), type.version()) ? null : ServerText.ADDITION_NONE;
		};
	}

	boolean wants(Extra extra) {
		return type != null && extras.contains(extra) && missing(extra) == null;
	}

	/** Vrai si le type choisi charge des plugins. */
	boolean plugins() {
		return type.kind().plugins();
	}

	void want(Extra extra, boolean wanted) {
		if (wanted) extras.add(extra);
		else extras.remove(extra);
	}

	private Component options() {
		List<Extra> chosen = Stream.of(Extra.values()).filter(this::wants).toList();
		return SetupText.OPTIONS.get((chosen.isEmpty() ? SetupText.NO_OPTION.get() : chosen.size() > 1 ? SetupText.SOME_OPTIONS.get(chosen.size()) : switch (chosen.getFirst()) {
			case LUCKPERMS -> SetupText.OPTION_LUCKPERMS.get();
			case OTHER_VERSIONS -> SetupText.OPTION_VERSIONS.get();
			case SKINS -> SetupText.OPTION_SKINS.get();
			case HORIZONS -> SetupText.OPTION_HORIZONS.get();
		}).getString());
	}

	private Set<Addition> additions() {
		return Stream.of(Extra.values()).filter(extra -> extra.addition != null && wants(extra)).map(extra -> extra.addition).collect(Collectors.toSet());
	}

	@Override
	protected void fill() {
		EditBox field = field(ServerText.NAME_FIELD.get(), LINE - NAME_LABEL - 4, SavedServer.MAX_NAME);
		field.setValue(name == null ? defaultName() : name);
		field.setResponder(value -> name = value);
		row(label(SetupText.NAME.get(), NAME_LABEL), field);

		Component typeLabel = type == null ? SetupText.TYPE_TO_CHOOSE.get().withStyle(ChatFormatting.YELLOW)
				: SetupText.TYPE.get(SetupText.nameOf(type.kind()).get().getString() + " (" + Text.safe(type.brand()) + ")");
		line(typeLabel, SetupText.TYPE_HELP, () -> go(new SetupTypeScreen(this)));
		if (reading != null) text(SetupText.FILE_READING.get().withStyle(ChatFormatting.GRAY));
		else if (refusal != null) text(refusal.copy().withStyle(ChatFormatting.RED));
		else if (type == null) {
			text((content.isEmpty() ? SetupText.NO_PLUGINS_YET.get(Platform.gameVersion()) : SetupText.MODDED.get(SetupText.list(content))).withStyle(ChatFormatting.YELLOW));
		}

		Component worldLabel = !worldChosen ? SetupText.WORLD_TO_CHOOSE.get().withStyle(ChatFormatting.YELLOW)
				: world == null ? SetupText.WORLD_NEW.get() : SetupText.WORLD_COPY.get(Text.safe(worldName));
		line(worldLabel, SetupText.WORLD_HELP, () -> go(worldPicker()));

		if (type != null) {
			Memory now = Memory.now();
			int chosen = memory();
			Button options = button(options(), LINE / 2 - 2, () -> go(new SetupOptionsScreen(this)));
			options.setTooltip(Tooltip.create(SetupText.OPTIONS_HELP.get()));
			row(button(ServerText.MEMORY_OF.get(ServerText.size(chosen)), LINE / 2 - 2,
					() -> go(new MemoryScreen(this, type.kind(), chosen, value -> memory = value))), options);
			Component advice = LocalServers.busy() ? ServerText.MEMORY_WHILE_RUNNING.get().withStyle(ChatFormatting.YELLOW)
					: ServerText.of(now.advice(type.kind(), chosen), type.kind());
			text(SetupText.MEMORY_USE.get(ServerText.size(Memory.realUse(chosen))).append(" ").append(advice));
		}
		// Dit avant la création : sinon il ne le découvrirait qu'à la porte de son serveur.
		if (type != null && !wants(Extra.SKINS) && Account.offline(minecraft.getUser().getProfileId())) {
			text(SetupText.HOST_OFFLINE.get().withStyle(ChatFormatting.YELLOW));
		}
		boolean refused = type != null && Setup.refuses(LocalServers.folder(), type.kind());
		if (refused) text(SetupText.REFUSED_FOLDER.get().withStyle(ChatFormatting.RED));

		Button create = button(SetupText.CREATE.get(), LINE / 2 - 2, this::create);
		create.active = type != null && worldChosen && !refused;
		create.setTooltip(Tooltip.create((type == null ? SetupText.CHOOSE_TYPE_FIRST : !worldChosen ? SetupText.CHOOSE_WORLD_FIRST : SetupText.CREATE_HELP).get()));
		row(create, button(Text.CANCEL.get(), LINE / 2 - 2, this::onClose));
	}

	private void line(Component label, SetupText help, Runnable action) {
		Button button = button(label, LINE, action);
		button.setTooltip(Tooltip.create(help.get()));
		row(button);
	}

	private String defaultName() {
		return world == null ? SetupText.DEFAULT_NAME.get().getString() : worldName;
	}

	private String finalName() {
		String clean = (name == null || name.isBlank() ? defaultName() : name).replaceAll("[\\p{C}§]", "").strip();
		if (clean.isEmpty()) clean = SetupText.DEFAULT_NAME.get().getString();
		return clean.length() > SavedServer.MAX_NAME ? clean.substring(0, SavedServer.MAX_NAME).strip() : clean;
	}

	private Screen worldPicker() {
		return new SetupWorldScreen(this, this::chooseWorld);
	}

	private void chooseWorld(LevelSummary summary) {
		worldChosen = true;
		// Cet écran n'a peut-être pas encore été affiché : son champ « minecraft » serait vide.
		world = summary == null ? null : Minecraft.getInstance().getLevelSource().getLevelPath(summary.getLevelId());
		worldName = summary == null ? null : summary.getLevelName();
	}

	// ---- De « Créer » au serveur créé ----

	private void create() {
		if (type.kind().mods()) {
			if (mods == null) beforeSorting();
			else chooseMods();
		} else if (world != null && !content.isEmpty()) {
			warnLoss(SetupText.LOSS.get(SetupText.list(content)), otherType(), () -> present(withoutContent()));
		} else {
			present(content.isEmpty() ? null : withoutContent());
		}
	}

	private Component withoutContent() {
		return SetupText.READY_CONTENT.get(SetupText.list(content)).withStyle(ChatFormatting.YELLOW);
	}

	/** Un serveur sans ces mods efface du monde tout ce qu'ils ont ajouté : jamais sans que le joueur l'ait lu. */
	private void warnLoss(MutableComponent why, SetupNoticeScreen.Action instead, Runnable anyway) {
		go(new SetupNoticeScreen(this, SetupText.LOSS_TITLE.get(), List.of(why.withStyle(ChatFormatting.YELLOW), SetupText.LOSS_SAFE.get()), instead,
				new SetupNoticeScreen.Action(SetupText.LOSS_ANYWAY.get(), anyway), new SetupNoticeScreen.Action(Text.CANCEL.get(), () -> go(this))));
	}

	private SetupNoticeScreen.Action otherType() {
		return new SetupNoticeScreen.Action(SetupText.OTHER_TYPE.get(), () -> go(new SetupTypeScreen(this)));
	}

	private void beforeSorting() {
		go(new SetupNoticeScreen(this, SetupText.MODS_TITLE.get(), List.of(SetupText.MODS_BEFORE.get(), SetupText.MODS_SENT.get().withStyle(ChatFormatting.YELLOW)),
				new SetupNoticeScreen.Action(SetupText.CONTINUE.get(), () -> go(new JobScreen<>(this, SetupText.MODS_SORTING.get(), this::sort, this::sorted))),
				new SetupNoticeScreen.Action(Text.CANCEL.get(), () -> go(this))));
	}

	private record Sorted(List<Candidate> mods, Map<String, Set<Path>> owners) {
	}

	/** Une liste vide si le dossier est vide, ou {@code null} s'il ne se lit pas : le serveur peut se créer sans. */
	private Sorted sort(Progress progress) throws ServerException {
		try {
			List<Candidate> found = ModCopy.sort(Platform.modsDirectory(), progress);
			return new Sorted(found, ModContent.owners(found.stream().map(Candidate::file).toList(), content, progress));
		} catch (ServerException | RuntimeException e) {
			progress.check();
			Sharing.LOGGER.warn("Serveurs : tri des mods impossible", e);
			return null;
		}
	}

	private void sorted(Sorted found) {
		if (found == null) {
			checkMods();
			return;
		}
		mods = found.mods;
		owners = found.owners;
		for (Candidate mod : mods) if (mod.needed()) copied.add(mod.file());
		chooseMods();
	}

	private void chooseMods() {
		if (mods.isEmpty()) checkMods();
		else go(new SetupModsScreen(this, mods, copied, this::checkMods));
	}

	/** Les contenus du jeu que le serveur n'aurait pas : mod décoché, dossier vide, ou mods illisibles. */
	private List<String> notCopied() {
		return ModContent.missing(content, owners, copied);
	}

	private void checkMods() {
		List<String> left = notCopied();
		if (left.isEmpty() || world == null) {
			present(modsToAdd());
			return;
		}
		warnLoss(SetupText.LOSS_LEFT.get(SetupText.list(left)), mods == null ? new SetupNoticeScreen.Action(Text.TRY_AGAIN.get(), this::beforeSorting)
				: mods.isEmpty() ? otherType() : new SetupNoticeScreen.Action(SetupText.REVIEW_MODS.get(), this::chooseMods), () -> present(modsToAdd()));
	}

	/** Ce qui reste à ajouter à la main avant le premier démarrage, ou {@code null}. Redit une fois le serveur créé. */
	private Component modsToAdd() {
		List<String> left = notCopied();
		if (left.isEmpty()) return mods == null ? SetupText.MODS_UNREAD.get().withStyle(ChatFormatting.YELLOW) : null;
		MutableComponent text = SetupText.MODS_FIRST.get(SetupText.list(left));
		if (world != null) text.append(" ").append(SetupText.MODS_FIRST_WORLD.get());
		return text.withStyle(ChatFormatting.YELLOW);
	}

	/** Ce qui sera téléchargé, puis le contrat de Minecraft : aucun fichier n'est demandé avant l'accord du joueur. */
	private void present(Component warning) {
		// Avec ce qu'il y a à dire sur le fichier du joueur, tout ne tiendrait pas sur un petit écran.
		if (warning == null || type.jar() == null) presentPrograms(warning);
		else go(new SetupNoticeScreen(this, SetupText.READY_TITLE.get(), List.of(warning), new SetupNoticeScreen.Action(SetupText.CONTINUE.get(),
				() -> presentPrograms(null)), new SetupNoticeScreen.Action(Text.BACK.get(), () -> go(this))));
	}

	private void presentPrograms(Component warning) {
		List<Setup.Program> programs = Setup.programs(type.choice(), type.kind(), type.brand(), wants(Extra.LUCKPERMS), wants(Extra.OTHER_VERSIONS), additions());
		go(new SetupReadyScreen(this, type, programs, agreed, warning, () -> {
			if (agreed) install();
			else go(new EulaScreen(this, () -> {
				agreed = true;
				install();
			}));
		}));
	}

	private void install() {
		Setup.Plan plan = new Setup.Plan(finalName(), type.choice(), type.jar(), type.version(), memory(), world,
				new Worlds.Host(minecraft.getUser().getName(), minecraft.getUser().getProfileId()),
				type.kind().mods() ? List.copyOf(copied) : List.of(), wants(Extra.LUCKPERMS), wants(Extra.OTHER_VERSIONS), additions(), agreed);
		Path folder = LocalServers.folder();
		ServerBook book = LocalServers.book();
		Path java = RunningServer.java();
		go(new JobScreen<>(this, SetupText.CREATING.get(Text.safe(plan.name())), progress -> Setup.create(plan, folder, java, book, progress), this::created));
	}

	private void created(Setup.Done done) {
		SavedServer server = done.server();
		Sharing.LOGGER.info("Serveurs : {} créé", server.brand());
		Screen sheet = new ServerScreen(parent instanceof ServersScreen ? parent : new ServersScreen(parent), server.id());
		List<Component> notes = new ArrayList<>();
		Component toAdd = type.kind().mods() ? modsToAdd() : null;
		if (toAdd != null) notes.add(toAdd);
		if (done.missing() != null) {
			Sharing.LOGGER.warn("Serveurs : LuckPerms pas installé", done.missing());
			notes.add(ServerText.of(done.missing().reason()).get().withStyle(ChatFormatting.YELLOW));
			notes.add(SetupText.WITHOUT_LUCKPERMS.get());
		} else if (done.luckPerms() != null) {
			if (!done.luckPerms().declared()) notes.add(SetupText.LUCKPERMS_EARLY.get(type.version()));
			addMissing(done.luckPerms(), notes);
		}
		if (done.sameVersionOnly() != null) {
			Sharing.LOGGER.warn("Serveurs : autres versions pas installées", done.sameVersionOnly());
			notes.add(ServerText.of(done.sameVersionOnly().reason()).get().withStyle(ChatFormatting.YELLOW));
			notes.add(SetupText.WITHOUT_VERSIONS.get());
		} else if (done.otherVersions() != null) {
			addMissing(done.otherVersions(), notes);
		}
		done.additions().forEach((addition, added) -> {
			if (added.missing() == null) {
				addMissing(added.installed(), notes);
				return;
			}
			Sharing.LOGGER.warn("Serveurs : {} pas installé", addition, added.missing());
			notes.add(ServerText.of(added.missing().reason()).get().withStyle(ChatFormatting.YELLOW));
			notes.add((addition == Addition.OFFLINE_ACCOUNTS ? SetupText.WITHOUT_SKINS : SetupText.WITHOUT_HORIZONS).get());
		});
		go(notes.isEmpty() ? sheet : new SetupNoticeScreen(sheet, SetupText.CREATED.get(), notes,
				new SetupNoticeScreen.Action(SetupText.SEE_SERVER.get(), () -> go(sheet))));
	}

	/** Ce que Portcraft n'a pas trouvé, à ajouter à la main. */
	private void addMissing(Installed done, List<Component> notes) {
		String needs = AddonText.clean(String.join(", ", done.missing()), 80);
		if (!needs.isEmpty()) notes.add((type.kind().plugins() ? AddonText.MISSING_PLUGINS : AddonText.MISSING_MODS).get(needs).withStyle(ChatFormatting.YELLOW));
	}
}
