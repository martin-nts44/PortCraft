package portcraft.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import portcraft.core.Guest;
import portcraft.roles.Known;
import portcraft.roles.Settings;
import portcraft.server.SavedServer;

/** Côté hôte : qui veut entrer, qui est là, et ce que chacun a le droit de faire. */
public final class PlayersScreen extends PagedScreen {
	private static final int PER_PAGE = 5;
	private static final int NAME = 92;

	/** {@code null} pour le monde solo en cours. */
	private final CompletableFuture<Place> server;
	private Object shown;

	/** Les joueurs du serveur s'il est partagé, sinon ceux du monde solo en cours. */
	public PlayersScreen(Screen parent) {
		this(parent, Sharing.sharedServer() == null ? null : CompletableFuture.completedFuture(Sharing.sharedServer()));
	}

	/** Les joueurs de ce serveur, même s'il est arrêté. */
	PlayersScreen(Screen parent, SavedServer server) {
		this(parent, Sharing.placeOf(server));
	}

	private PlayersScreen(Screen parent, CompletableFuture<Place> server) {
		super((server == null ? Text.PLAYERS_AND_ROLES : Text.PLAYERS).get(), parent);
		this.server = server;
	}

	/** {@code null} tant que la liste n'est pas lue. */
	private Place place() {
		if (server != null) return server.getNow(null);
		IntegratedServer world = minecraft.getSingleplayerServer();
		return world == null ? null : new SoloWorld(world);
	}

	@Override
	protected void fill() {
		Place place = place();
		if (place != null) {
			shown = place.version();
			if (place.server()) text(Text.SERVER_RIGHTS.get().withStyle(ChatFormatting.GRAY));
			List<Runnable> lines = new ArrayList<>();
			for (Guest guest : place.requests()) lines.add(() -> request(place, guest));
			place.known().stream()
					.sorted(Comparator.comparing(Known::banned).thenComparing(player -> !player.online()).thenComparing(Known::name))
					.forEach(player -> lines.add(() -> player(place, player)));
			if (lines.isEmpty()) text((place.server() ? Text.NO_PLAYER_ON_SERVER : Text.NO_PLAYER).get());
			for (Runnable line : pageOf(lines, PER_PAGE)) line.run();
			pageButtons(lines, PER_PAGE);
		}
		if (server != null) {
			button(Text.BACK.get(), this::onClose);
			return;
		}
		row(button(Text.ROLES.get(), 150, () -> Screens.open(minecraft, new RolesScreen(this))),
				button(Text.BACK.get(), 150, this::onClose));
	}

	private void request(Place place, Guest guest) {
		row(label(Text.WANTS_IN.get(Text.safe(guest.name())).withStyle(ChatFormatting.YELLOW), 160),
				button(Text.ACCEPT.get(), 70, () -> place.accept(guest)),
				button(Text.REFUSE.get(), 70, () -> place.refuse(guest)));
	}

	private void player(Place place, Known player) {
		String name = Text.safe(player.name());
		if (player.banned()) {
			row(label(Text.BANNED_PLAYER.get(name).withStyle(ChatFormatting.RED), 160),
					button(Text.UNBAN.get(), 70, () -> place.unban(player.id())),
					button(Text.FORGET.get(), 70, () -> place.forget(player.id())));
			return;
		}
		Component shownName = Text.literal(name).withStyle(player.online() ? ChatFormatting.GREEN : ChatFormatting.GRAY);
		if (place.server()) {
			row(label(shownName, 160), leave(place, player, 70), button(Text.BAN.get(), 70, () -> place.ban(player.id())));
			return;
		}
		var role = button(Text.nameOf(Settings.role(player.roleId())), 88, () -> Screens.open(minecraft, new RolePickScreen(this,
				Text.ROLE_OF.get(name), player.roleId(), chosen -> place.setRole(player.id(), chosen.id()))));
		row(label(shownName, NAME), role, leave(place, player, 58), button(Text.BAN.get(), 58, () -> place.ban(player.id())));
	}

	/** Expulser quelqu'un qui est là, oublier quelqu'un qui n'y est pas. */
	private Button leave(Place place, Known player, int width) {
		return player.online() ? button(Text.KICK.get(), width, () -> place.kick(player.id()))
				: button(Text.FORGET.get(), width, () -> place.forget(player.id()));
	}

	@Override
	public void tick() {
		Place place = place();
		if (place != null && !place.version().equals(shown)) rebuildWidgets();
	}
}
