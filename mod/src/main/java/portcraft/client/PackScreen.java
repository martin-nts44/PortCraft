package portcraft.client;

import java.net.URI;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import portcraft.Platform;
import portcraft.mods.CurseForgePages;
import portcraft.mods.ModSheet;
import portcraft.mods.MrPack;
import portcraft.mods.MrPack.Included;
import portcraft.mods.MrPack.Written;
import portcraft.mods.SheetMod;
import portcraft.server.ServerException;
import portcraft.server.ServerException.Reason;

/** L'installation à part est prête : comment la donner à son launcher, et ce qu'il faut y ajouter soi-même. */
final class PackScreen extends ColumnScreen {
	/** En dessous, mieux vaut demander à son ami avant d'installer un mod. */
	private static final long KNOWN = 1000;

	private final ModSheet host;
	private final Written pack;

	private PackScreen(Screen parent, ModSheet host, Written pack) {
		super(ModText.PACK_TITLE.get(), parent);
		this.host = host;
		this.pack = pack;
	}

	/**
	 * Le bouton qui prépare cette installation, partagé entre les écrans.
	 *
	 * @param before prévient l'hôte que ce joueur n'entrera pas tout de suite : lire la suite peut prendre du temps
	 */
	static Button button(ColumnScreen from, ModSheet host, int width, Runnable before) {
		Button button = from.button(ModText.SEPARATE.get(), width, () -> {
			before.run();
			Path folder = FriendMods.folder().resolve("installations");
			Path portcraft = carries(host) ? Platform.modJar() : null;
			from.go(new JobScreen<>(from, ModText.MAKING_PACK.get(), progress -> {
				if (carries(host) && portcraft == null) throw new ServerException(Reason.NOT_AVAILABLE, "le fichier de Portcraft est introuvable");
				return MrPack.write(host, host.host(), portcraft, folder, progress);
			}, written -> from.go(new PackScreen(from, host, written))));
		});
		button.active = available(host);
		button.setTooltip(Tooltip.create((button.active ? ModText.SEPARATE_HELP : supported(host) ? ModText.SEPARATE_NO_VERSION : ModText.SEPARATE_IMPOSSIBLE).get()));
		return button;
	}

	/** Portcraft doit tourner dans cette installation. Un serveur à plugins, lui, ne demande que la bonne version du jeu. */
	static boolean available(ModSheet host) {
		return supported(host) && !host.loaderVersion().isEmpty();
	}

	private static boolean supported(ModSheet host) {
		return List.of("fabric", "neoforge", "forge").contains(host.loader());
	}

	/** Vrai si le Portcraft de ce joueur y marchera aussi : celui pour Forge est un fichier à part. */
	private static boolean carries(ModSheet host) {
		return host.loader().equals("forge") == Platform.loader().equals("forge");
	}

	@Override
	protected void fill() {
		text(ModText.PACK_READY.get(AddonText.clean(pack.file().getFileName().toString(), 60), pack.included().size()));
		text(ModText.PACK_MODRINTH.get().append("\n").append(ModText.PACK_PRISM.get()));
		text(ModText.PACK_OFFICIAL.get().withStyle(ChatFormatting.GRAY));
		if (!carries(host)) text(ModText.PACK_PORTCRAFT.get(OtherGameScreen.loaderName(host.loader())).withStyle(ChatFormatting.YELLOW));
		text(ModText.PACK_LINK.get());
		List<String> littleKnown = pack.included().stream().filter(PackScreen::littleKnown).map(PackScreen::name).toList();
		if (!littleKnown.isEmpty()) text(ModText.PACK_LITTLE_KNOWN.get(ModSwapScreen.names(littleKnown)).withStyle(ChatFormatting.YELLOW));
		if (!pack.byHand().isEmpty()) {
			button(ModText.PACK_BY_HAND.get(pack.byHand().size()).withStyle(ChatFormatting.YELLOW), () -> go(new ByHand(this)));
		}
		Button see = button(ModText.PACK_SEE.get(), HALF, () -> go(new Inside(this)));
		see.active = !pack.included().isEmpty();
		row(see, button(ServerText.OPEN_FOLDER.get(), HALF, () -> Folders.open(pack.file().getParent())), button(Text.DONE.get(), HALF, this::onClose));
	}

	private static boolean littleKnown(Included mod) {
		return mod.project() == null || mod.project().downloads() < KNOWN;
	}

	/** Le nom donné par Modrinth, ou celui du fichier : l'hôte pourrait en annoncer un autre. */
	private static String name(Included mod) {
		return AddonText.clean(mod.project() != null ? mod.project().title() : mod.file().file(), 60);
	}

	/** Tous les mods que cette installation contiendra : aucun ne doit y entrer sans être nommé. */
	private static final class Inside extends PagedScreen {
		private static final int NAME = 308;

		private final List<Included> mods;

		Inside(PackScreen pack) {
			super(ModText.PACK_INSIDE.get(), pack);
			mods = pack.pack.included().stream().sorted(Comparator.comparing(PackScreen::littleKnown).reversed()
					.thenComparing(PackScreen::name, String.CASE_INSENSITIVE_ORDER)).toList();
		}

		@Override
		protected void fill() {
			int perPage = AddonsScreen.rows(7, height);
			for (Included mod : pageOf(mods, perPage)) {
				String detail = mod.project() == null ? ModText.RECAP_LITTLE_KNOWN.get().getString()
						: AddonText.ABOUT.get(AddonText.clean(mod.project().author(), 24), AddonText.license(mod.project()), AddonText.count(mod.project().downloads())).getString();
				row(label(name(mod), littleKnown(mod) ? ChatFormatting.YELLOW : ChatFormatting.WHITE, detail, NAME));
			}
			pageButtons(mods, perPage);
			button(Text.BACK.get(), this::onClose);
		}
	}

	/** Les mods que Modrinth ne connaît pas, avec la page où les prendre. */
	private static final class ByHand extends PagedScreen {
		private static final int NAME = 196;
		private static final int PAGE = 108;

		private final PackScreen pack;

		ByHand(PackScreen pack) {
			super(ModText.BY_HAND_LIST.get(), pack);
			this.pack = pack;
		}

		@Override
		protected void fill() {
			text(ModText.BY_HAND_HELP.get());
			text(ModText.CHECK_ADDRESS.get().withStyle(ChatFormatting.YELLOW));
			List<SheetMod> mods = pack.pack.byHand();
			int perPage = AddonsScreen.rows(4, height);
			for (SheetMod mod : pageOf(mods, perPage)) {
				String file = AddonText.clean(mod.file(), 60);
				Button page = button(ModText.CURSEFORGE_PAGE.get(), PAGE, () -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(address(mod)), true));
				row(label(AddonText.clean(mod.name(), 60), ChatFormatting.WHITE, file.isEmpty() ? FriendModsScreen.version(mod.version()) : file, NAME), page);
			}
			pageButtons(mods, perPage);
			button(Text.BACK.get(), this::onClose);
		}

		/** Fabriquée ici, à partir de numéros contrôlés : l'hôte ne donne jamais d'adresse. */
		private String address(SheetMod mod) {
			String page = CurseForgePages.file(mod.origin());
			if (page == null) page = CurseForgePages.project(mod.origin());
			return page != null ? page : CurseForgePages.search(mod.name().isBlank() ? mod.id() : mod.name(), false, pack.host.loader(), pack.host.gameVersion());
		}
	}
}
