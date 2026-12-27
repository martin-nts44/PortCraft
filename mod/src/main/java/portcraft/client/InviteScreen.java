package portcraft.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.core.Account;
import portcraft.core.HostSession.Phase;
import portcraft.server.Protocols;
import portcraft.server.RunningServer;

/** Côté hôte : ouvrir le monde ou le serveur, copier l'invitation, arrêter. Ni le lien ni le code ne sont affichés. */
public final class InviteScreen extends ColumnScreen {
	private static InviteScreen open;

	/** Ce que « Ouvrir » partagera : le serveur lancé par Portcraft, ou le monde solo en cours. */
	private final boolean forServer;
	/** Vrai si ce serveur ne vérifie pas les comptes. Lu hors du fil du jeu. */
	private final CompletableFuture<Boolean> offline;
	/**
	 * Ce qui a été copié depuis l'ouverture de cet écran. Oublié ensuite : le presse-papiers a pu changer entre-temps, et l'hôte
	 * enverrait autre chose à ses amis.
	 */
	private Text copied = Text.NOT_COPIED;
	private Object shown;

	/** Inviter dans le monde solo en cours. */
	public InviteScreen(Screen parent) {
		this(parent, false);
	}

	private InviteScreen(Screen parent, boolean forServer) {
		super(Text.INVITE_FRIENDS.get(), parent);
		this.forServer = forServer;
		RunningServer running = forServer ? LocalServers.running() : null;
		offline = running == null ? CompletableFuture.completedFuture(false)
				: LocalServers.later(() -> SharedServer.offline(running.server().directory()));
	}

	/** Inviter sur le serveur lancé par Portcraft, depuis l'écran titre comme en jeu. */
	static InviteScreen ofServer(Screen parent) {
		return new InviteScreen(parent, true);
	}

	/** Prévient l'hôte dont le jeu est lancé avec un compte hors ligne. Seulement pour un monde solo : un serveur vérifie les comptes lui-même. */
	static void offlineAccount(ColumnScreen screen) {
		if (!Account.offline(Minecraft.getInstance().getUser().getProfileId())) return;
		screen.text(Text.OFFLINE_ACCOUNT.get().withStyle(ChatFormatting.RED));
	}

	/** Vrai si l'écran affiché montre déjà le partage en cours. */
	static boolean isOpen() {
		return open != null && open.forServer == Sharing.ofServer();
	}

	/** Le partage vient d'être prêt pendant que l'écran est ouvert : l'hôte n'a plus qu'à coller. */
	static void copyLink() {
		open.copy(Text.LINK_COPIED);
	}

	private void copy(Text what) {
		if (what == Text.LINK_COPIED) Sharing.copyLink(minecraft);
		else Sharing.copyCode(minecraft);
		copied = what;
	}

	@Override
	protected void fill() {
		open = this;
		shown = state();
		Phase phase = phase();
		if (otherIsShared()) {
			// Copier ici l'invitation enverrait les amis ailleurs que là où l'hôte le croit.
			text((forServer ? Text.WORLD_SHARED : Text.SERVER_SHARED).get().withStyle(ChatFormatting.YELLOW));
			button(Text.STOP_SHARING.get(), this::stop);
		} else if (problem() != null) {
			text(problem().copy().withStyle(ChatFormatting.RED));
			button(Text.TRY_AGAIN.get(), this::start);
		} else if (phase == null) {
			text(Text.INTRO_LOCAL.get());
			text(Text.INTRO_RELAY.get());
			text(Text.INTRO_DOWNLOAD.get().withStyle(ChatFormatting.GRAY));
			text(Text.INTRO_TRUST.get().withStyle(ChatFormatting.YELLOW));
			if (!forServer) offlineAccount(this);
			if (offline.getNow(false)) text(Text.SERVER_OFFLINE.get().withStyle(ChatFormatting.RED));
			HostScreen.askButton(this);
			button((forServer ? Text.OPEN_SERVER : Text.OPEN_WORLD).get(), this::start);
		} else if (phase == Phase.READY) {
			text((forServer ? Text.SERVER_READY : Text.READY).get().withStyle(ChatFormatting.GREEN));
			text(copied.get());
			text(Text.CODE_HIDDEN.get().withStyle(ChatFormatting.GRAY));
			String versions = versions(Sharing.accepted());
			if (versions != null) text(ServerText.OTHERS_ACCEPTED.get(versions, hostVersion()).withStyle(ChatFormatting.GRAY));
			text(friends());
			row(button(Text.COPY_LINK.get(), HALF, () -> copy(Text.LINK_COPIED)),
					button(Text.COPY_CODE.get(), HALF, () -> copy(Text.CODE_COPIED)));
			button(playersLabel(), () -> Screens.open(minecraft, new PlayersScreen(this)));
			button(Text.STOP_SHARING.get(), this::stop);
		} else {
			text(switch (phase) {
				case DOWNLOADING -> Text.DOWNLOADING.get(Sharing.downloadPercent());
				case CHECKING -> Text.CHECKING.get(Sharing.phaseSeconds());
				default -> Text.STARTING.get();
			});
			if (phase == Phase.CHECKING) text(Text.CHECKING_TIME.get());
			text((forServer ? Text.KEEP_PLAYING_SERVER : Text.KEEP_PLAYING).get().withStyle(ChatFormatting.GRAY));
			button(Text.STOP_SHARING.get(), this::stop);
		}
		if (forServer) button(Text.BACK.get(), this::onClose);
		else row(WorldSettingsScreen.button(this, HALF), button(Text.BACK.get(), HALF, this::onClose));
	}

	/** Il n'y a qu'un partage à la fois : celui du serveur bloque celui du monde solo, et inversement. */
	private boolean otherIsShared() {
		return Sharing.active() && Sharing.ofServer() != forServer;
	}

	private Phase phase() {
		return Sharing.ofServer() == forServer ? Sharing.phase() : null;
	}

	private Component problem() {
		return Sharing.ofServer() == forServer ? Sharing.problem() : null;
	}

	private Component playersLabel() {
		int waiting = Sharing.requests().size();
		if (waiting == 0) return (forServer ? Text.PLAYERS : Text.PLAYERS_AND_ROLES).get();
		return (forServer ? Text.PLAYERS_ONLY_WAITING : Text.PLAYERS_WAITING).get(waiting).withStyle(ChatFormatting.YELLOW);
	}

	private static Component friends() {
		int count = Sharing.friends();
		if (count == 0) return Text.NO_FRIEND_YET.get();
		return count == 1 ? Text.ONE_FRIEND.get() : Text.MANY_FRIENDS.get(count);
	}

	/** « 1.21 à 26.4.1 », ou {@code null} s'il n'y a que la version d'ici : l'invitation la dit déjà. */
	private static String versions(List<Integer> accepted) {
		if (accepted.size() < 2) return null;
		List<Integer> protocols = accepted.stream().sorted().toList();
		List<String> ranges = new ArrayList<>();
		int first = 0;
		for (int i = 0; i < protocols.size(); i++) {
			// Une version peut manquer au milieu : l'hôte l'a bloquée, ou elle ne marche pas avec la sienne.
			if (i + 1 < protocols.size() && protocols.get(i + 1) == protocols.get(i) + 1) continue;
			List<String> oldest = Protocols.versions(protocols.get(first));
			List<String> newest = Protocols.versions(protocols.get(i));
			if (oldest.isEmpty() || newest.isEmpty()) return null;
			boolean alone = oldest.getFirst().equals(newest.getLast());
			ranges.add(alone ? newest.getLast() : ServerText.OTHERS_RANGE.get(oldest.getFirst(), newest.getLast()).getString());
			first = i + 1;
		}
		return String.join(", ", ranges);
	}

	/** La version à conseiller à tous : celle du serveur, ou celle du jeu pour un monde solo. */
	private String hostVersion() {
		RunningServer running = forServer ? LocalServers.running() : null;
		String version = running == null ? null : running.server().gameVersion();
		return version == null ? Sharing.gameVersion() : Text.safe(version);
	}

	private void start() {
		copied = Text.NOT_COPIED;
		if (forServer) Sharing.startServer(minecraft);
		else Sharing.start(minecraft);
		rebuildWidgets();
	}

	private void stop() {
		Sharing.stop();
		rebuildWidgets();
	}

	/** Tout ce qui change l'affichage, et rien d'autre : l'écran n'est reconstruit que si c'est utile. */
	private Object state() {
		Phase phase = phase();
		return Arrays.asList(copied, otherIsShared(), offline.getNow(false), phase, problem(), phase == Phase.DOWNLOADING ? Sharing.downloadPercent() : 0,
				phase == Phase.CHECKING ? Sharing.phaseSeconds() : 0, phase == Phase.READY ? Sharing.friends() : 0, Sharing.requests().size(),
				Sharing.accepted());
	}

	@Override
	public void tick() {
		if (!Objects.equals(shown, state())) rebuildWidgets();
	}

	@Override
	public void removed() {
		if (open == this) open = null;
	}
}
