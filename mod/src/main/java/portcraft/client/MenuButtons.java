package portcraft.client;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import portcraft.core.Guest;

/** Ce que le mod ajoute aux menus du jeu. */
public final class MenuButtons {
	private static final int ICON_BUTTON = 20;
	private static final int ICON_GAP = 4;
	/** Juste assez pour « Préparer la carte ». Avec le bouton voisin, la plus petite fenêtre du jeu est pleine. */
	private static final int MAP_BUTTON = 108;

	/** Les deux boutons côte à côte du dernier écran titre ouvert. */
	private static Button multiplayer;
	private static AbstractWidget icon;

	private MenuButtons() {
	}

	/** Écran titre : raccourcit le bouton Multijoueur et renvoie le petit bouton du mod, à placer à côté. {@code null} s'il est introuvable. */
	public static AbstractWidget title(Screen from) {
		Sharing.forgetNextWorld();
		MapPlan.forget();
		for (GuiEventListener child : from.children()) {
			if (!(child instanceof Button found) || !isMultiplayer(found.getMessage())) continue;
			multiplayer = found;
			multiplayer.setWidth(multiplayer.getWidth() - ICON_BUTTON - ICON_GAP);
			SpriteIconButton button = SpriteIconButton.builder(Text.PORTCRAFT.get(),
					// Partir d'un identifiant du jeu évite de nommer sa classe, renommée en 1.21.11.
					pressed -> open(new PortcraftScreen(from)), true).sprite(Screen.MENU_BACKGROUND.withPath("portcraft/menu"), 16, 16).build();
			button.setWidth(ICON_BUTTON);
			button.setTooltip(Tooltip.create(Text.PORTCRAFT_HELP.get()));
			icon = button;
			followMultiplayer();
			return button;
		}
		return null;
	}

	/**
	 * Notre bouton vient d'être ajouté en dernier : on le range juste après Multijoueur. La touche Tab suit cet ordre,
	 * et Mod Menu aussi : il décale différemment ce qui vient avant et après sa propre ligne.
	 */
	public static <T> void moveNextToMultiplayer(List<T> widgets) {
		int place = widgets.indexOf(multiplayer) + 1;
		if (place > 0) widgets.add(place, widgets.remove(widgets.size() - 1));
	}

	/** À chaque tick : si un autre mod déplace Multijoueur, le petit bouton le suit. */
	public static void followMultiplayer() {
		if (icon == null) return;
		int x = multiplayer.getX() + multiplayer.getWidth() + ICON_GAP;
		if (icon.getX() != x) icon.setX(x);
		if (icon.getY() != multiplayer.getY()) icon.setY(multiplayer.getY());
	}

	/** Par la clé de traduction, et non le texte : cela marche dans toutes les langues. */
	private static boolean isMultiplayer(Component label) {
		return label.getContents() instanceof TranslatableContents text && text.getKey().equals("menu.multiplayer");
	}

	/**
	 * Menu pause : inviter, ou répondre à quelqu'un qui attend. {@code null} chez quelqu'un d'autre, sauf si l'hôte y joue
	 * pendant que son propre serveur est partagé : c'est là qu'il répond aux demandes.
	 */
	public static Button pause(Screen from) {
		Minecraft minecraft = Minecraft.getInstance();
		boolean solo = minecraft.hasSingleplayerServer();
		if (!solo && !LocalServers.playing(minecraft) && !Sharing.active()) return null;
		return Button.builder(pauseLabel(), pressed -> open(!Sharing.requests().isEmpty() ? new PlayersScreen(from)
				: solo ? new InviteScreen(from) : InviteScreen.ofServer(from))).bounds(0, 0, ColumnScreen.WIDE, 20).build();
	}

	public static Component pauseLabel() {
		List<Guest> waiting = Sharing.requests();
		if (waiting.size() == 1) return Text.WANTS_IN.get(Text.safe(waiting.get(0).name())).withStyle(ChatFormatting.YELLOW);
		if (!waiting.isEmpty()) return Text.MANY_WANT_IN.get(waiting.size()).withStyle(ChatFormatting.YELLOW);
		if (!Sharing.ready()) return Text.INVITE_FRIENDS.get();
		return (Sharing.ofServer() ? Text.SERVER_OPEN_BUTTON : Text.WORLD_OPEN_BUTTON).get();
	}

	/** Menu pause d'un monde solo : préparer la carte, ou voir où ça en est. {@code null} sans Distant Horizons ni Chunky. */
	public static Button map(Screen from) {
		Minecraft minecraft = Minecraft.getInstance();
		if (!minecraft.hasSingleplayerServer() || MapWork.tools().isEmpty()) return null;
		Button button = Button.builder(mapLabel(), pressed -> open(new SoloMapScreen(from))).bounds(0, 0, MAP_BUTTON, 20).build();
		button.setTooltip(Tooltip.create(MapText.BUTTON_HELP.get()));
		return button;
	}

	public static Component mapLabel() {
		return SoloMapScreen.label();
	}

	/** Écran de création d'un monde : préparer sa carte dès l'arrivée. {@code null} sans Distant Horizons ni Chunky. */
	public static AbstractWidget createWorld(Screen from) {
		MapPlan.choosing();
		if (MapWork.tools().isEmpty()) return null;
		Button button = Button.builder(NewWorldMapScreen.label(), pressed -> open(new NewWorldMapScreen(from))).width(210).build();
		button.setTooltip(Tooltip.create(MapText.BUTTON_HELP.get()));
		return button;
	}

	public static Button join(Screen from) {
		return Button.builder(Text.JOIN_FRIEND.get(), pressed -> open(new JoinScreen(from))).bounds(8, 6, 96, 20).build();
	}

	/**
	 * Liste des mondes : prévient que les mods ont été changés pour un ami, ou, après « Héberger », rappelle ce qui va se passer.
	 * {@code null} s'il n'y a rien à dire ou si la place manque.
	 */
	public static AbstractWidget hostHint(Screen from) {
		MapPlan.forget();
		int room = (from.width - 200) / 2 - 16;
		boolean changed = FriendMods.changed() != null;
		if (!changed && !Sharing.sharesNextWorld() || room < 70) return null;
		Component text = (changed ? ModText.SOLO_HINT.get(FriendMods.changedFor()) : Text.HOST_HINT.get()).withStyle(ChatFormatting.YELLOW);
		MultiLineTextWidget hint = new MultiLineTextWidget(text, Minecraft.getInstance().font);
		if (changed) hint.setTooltip(Tooltip.create(ModText.SOLO_HINT_HELP.get()));
		hint.setMaxWidth(room);
		hint.setX(8);
		hint.setY(6);
		return hint;
	}

	private static void open(Screen screen) {
		Screens.open(Minecraft.getInstance(), screen);
	}
}
