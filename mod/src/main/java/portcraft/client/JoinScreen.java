package portcraft.client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import portcraft.Platform;
import portcraft.core.GuestGate;
import portcraft.core.HostGate;
import portcraft.core.Identity;
import portcraft.core.Invite;
import portcraft.core.PortcraftException;
import portcraft.core.Situation;
import portcraft.mods.Finding;
import portcraft.mods.Finding.Kind;
import portcraft.mods.LocalMods;
import portcraft.mods.ModCheck;
import portcraft.mods.ModSheet;

/** Côté ami : coller le code ou le lien, attendre au besoin l'accord de l'hôte, comparer les deux jeux, puis entrer dans le monde. */
public final class JoinScreen extends ColumnScreen {
	static final int INVITE_LENGTH = 1024;
	/** Une demi-seconde, en ticks : « Annuler » arrive là où se trouvait « Rejoindre », et un double clic annulerait tout. */
	private static final int DOUBLE_CLICK = 10;
	/** La liaison de la dernière partie rejointe ; elle se ferme seule, ou quand on rejoint quelqu'un d'autre. */
	private static GuestGate lastGate;
	private static int portcraftPort;
	/** Le dernier monde rejoint, tel que le jeu et les autres mods le voient. */
	private static ServerData joined;

	private String code;
	/** Le code vient de l'écran précédent : inutile de le redemander. */
	private boolean joinAtOnce;
	private boolean codeFound;
	private Component problem;
	private Attempt attempt;
	private boolean waitingShown;
	private Button cancel;
	/** Depuis combien de ticks ce bouton est là. */
	private int cancelTicks;

	/** Une tentative en arrière-plan. L'interrompre annule aussi la demande affichée chez l'hôte. */
	private static final class Attempt {
		final CompletableFuture<GuestGate> result = new CompletableFuture<>();
		final long since = System.nanoTime();
		final Invite invite;
		volatile boolean waiting;
		/** Ce que l'ami doit lire avant d'entrer, dès que la fiche de l'hôte est arrivée. */
		volatile Review review;
		/** Vrai pendant qu'un autre écran le montre : quitter celui-ci n'abandonne alors rien. */
		boolean reading;
		/** Un mod change les blocs du jeu, sans empêcher d'entrer. */
		volatile boolean blocksDiffer;
		Thread thread;

		Attempt(Invite invite) {
			this.invite = invite;
		}
	}

	/**
	 * Ce qui diffère entre l'hôte et ce jeu.
	 *
	 * @param otherGame vrai si changer quelques mods ne suffit pas, ou si seule la version de Minecraft diffère
	 * @param answer vrai pour entrer ; annulée si l'hôte n'attend plus ou si l'ami abandonne
	 */
	private record Review(ModSheet host, List<Finding> findings, boolean otherGame, CompletableFuture<Boolean> answer) {
	}

	public JoinScreen(Screen parent) {
		this(parent, null);
	}

	JoinScreen(Screen parent, String code) {
		super(Text.JOIN_FRIEND.get(), parent);
		this.code = code;
		this.joinAtOnce = code != null;
	}

	/** Vrai si cette connexion passe par notre liaison chiffrée. */
	public static boolean isPortcraft(SocketAddress address) {
		return address instanceof InetSocketAddress ip && ip.getPort() == portcraftPort && HostGate.THIS_PC.equals(ip.getAddress());
	}

	static ServerData joined() {
		return joined;
	}

	/** L'aller-retour jusqu'à l'hôte dont on a rejoint le monde, ou -1 si on ne joue pas chez lui ou si rien n'est encore mesuré. */
	static int tripMillis(Minecraft minecraft) {
		return lastGate == null || joined == null || minecraft.getCurrentServer() != joined ? -1 : lastGate.tripMillis();
	}

	public static Component transferRefused() {
		return Text.TRANSFER_REFUSED.get();
	}

	@Override
	protected void fill() {
		if (joinAtOnce || attempt != null) {
			waitingShown = attempt != null && attempt.waiting;
			text(waitingShown ? Text.WAITING_FOR_HOST.get().withStyle(ChatFormatting.YELLOW) : Text.JOINING.get());
			cancel = button(Text.CANCEL.get(), this::cancel);
			cancel.active = cancelTicks >= DOUBLE_CLICK;
			return;
		}
		cancel = null;
		if (code == null) {
			code = codeFromClipboard(minecraft);
			codeFound = !code.isEmpty();
		}
		if (problem != null) text(problem.copy().withStyle(ChatFormatting.RED));
		else text(codeFound ? Text.CODE_FOUND.get() : Text.PASTE_CODE.get());

		EditBox field = field(Text.CODE_FIELD.get(), 260, INVITE_LENGTH);
		field.setValue(code);
		field.setResponder(value -> code = value);
		row(field);
		button(Text.JOIN.get(), this::join);
		button(Text.BACK.get(), this::onClose);
	}

	/** Le code contenu dans le presse-papiers, ou une chaîne vide. */
	static String codeFromClipboard(Minecraft minecraft) {
		try {
			return Invite.decode(minecraft.keyboardHandler.getClipboard()).encode();
		} catch (PortcraftException e) {
			return "";
		}
	}

	private void join() {
		joinAtOnce = false;
		cancelTicks = 0;
		if (minecraft.level != null) {
			// Un autre mod peut garder un monde ouvert derrière ses menus. Le jeu, lui, attendrait sans fin qu'il se ferme.
			show(ServerText.LEAVE_GAME_FIRST.get());
			return;
		}
		Invite invite;
		try {
			invite = Invite.decode(code);
		} catch (PortcraftException e) {
			show(Text.of(e.reason()).get());
			return;
		}
		Attempt started = new Attempt(invite);
		String name = minecraft.getUser().getName();
		Situation situation = new Situation(SharedConstants.getProtocolVersion(), Sharing.gameVersion(), Platform.loader());
		started.thread = Thread.ofPlatform().daemon().name("portcraft-rejoindre").unstarted(() -> {
			try {
				Identity identity = Identity.loadOrCreate(Sharing.directory().resolve("identity.key"));
				GuestGate gate = GuestGate.open(invite, identity, name, situation, () -> started.waiting = true, card -> review(started, card));
				// Annulé entre-temps : personne n'utilisera cette liaison.
				if (!started.result.complete(gate)) gate.close();
			} catch (IOException | RuntimeException e) {
				started.result.completeExceptionally(e);
			}
		});
		attempt = started;
		problem = null;
		started.thread.start();
		rebuildWidgets();
	}

	/**
	 * L'hôte a accepté et montre sa fiche : l'ami entre-t-il ? Appelé hors du fil du jeu. S'il n'y a rien à lui dire, il entre aussitôt.
	 * Sinon la réponse attend qu'il ait lu un écran ; elle est annulée si l'hôte n'attend plus ou si l'ami abandonne.
	 */
	private static CompletableFuture<Boolean> review(Attempt attempt, byte[] card) {
		attempt.waiting = false;
		ModSheet host;
		try {
			host = ModSheet.read(card);
		} catch (IOException e) {
			return CompletableFuture.failedFuture(e);
		}
		int protocol = SharedConstants.getProtocolVersion();
		// Sans comparaison possible, seule la version de Minecraft décide.
		CompletableFuture<Boolean> blindly = CompletableFuture.completedFuture(host.known() ? host.accepts(protocol) : attempt.invite.protocol() == protocol);
		if (!host.known()) return blindly;
		List<Finding> findings;
		boolean otherGame;
		try {
			LocalMods mine = LocalGame.mine();
			findings = ModCheck.compare(host, mine);
			// Avec un autre chargeur où rien ne bloque, l'ami entre comme les autres ; s'il a des mods en trop, la liste les montre.
			otherGame = !host.accepts(protocol) || ModCheck.crossing(host, mine) == ModCheck.Crossing.SEPARATE;
		} catch (RuntimeException | LinkageError e) {
			// Mieux vaut laisser essayer que refuser à cause de nous.
			// Le message pourrait citer un mod ou un dossier.
			Sharing.LOGGER.warn("Rejoindre : la comparaison des mods a échoué ({})", e.getClass().getSimpleName());
			return blindly;
		}
		long blocking = findings.stream().filter(Finding::blocking).count();
		Sharing.LOGGER.info("Rejoindre : {} différences, dont {} qui bloquent", findings.size(), blocking);
		attempt.blocksDiffer = findings.stream().anyMatch(finding -> finding.kind() == Kind.BLOCK_STATES);
		if (blocking == 0 && host.protocol() == protocol) return CompletableFuture.completedFuture(true);
		CompletableFuture<Boolean> answer = new CompletableFuture<>();
		attempt.review = new Review(host, findings, otherGame || blocking == 0, answer);
		return answer;
	}

	/** Ouvre l'écran qui montre ce qui diffère. Il ne connaît que sa réponse : la liaison reste ici. */
	private void read(Attempt asked) {
		Review review = asked.review;
		asked.review = null;
		asked.reading = true;
		go(review.otherGame ? new OtherGameScreen(this, review.host, review.findings, review.answer::complete)
				: new FriendModsScreen(this, review.host, review.findings, review.answer::complete).rejoining(asked.invite));
		// Après l'ouverture : l'hôte a pu arrêter entre-temps, et l'écran doit alors se refermer aussitôt.
		review.answer.whenComplete((enter, gone) -> minecraft.execute(() -> answered(asked, enter)));
	}

	/** @param enter {@code null} si l'hôte n'attend plus : l'écran ouvert se ferme, et celui-ci dit pourquoi */
	private void answered(Attempt asked, Boolean enter) {
		asked.reading = false;
		if (attempt != asked) return;
		// Il renonce à entrer maintenant : l'écran ouvert continue sans l'hôte, et il n'y a pas d'erreur à montrer.
		if (Boolean.FALSE.equals(enter)) {
			attempt = null;
			return;
		}
		cancelTicks = 0;
		go(this);
	}

	private void show(Component message) {
		problem = message;
		rebuildWidgets();
	}

	private void cancel() {
		joinAtOnce = false;
		abandon();
		rebuildWidgets();
	}

	private void abandon() {
		Attempt abandoned = attempt;
		attempt = null;
		if (abandoned == null) return;
		if (abandoned.result.cancel(false)) abandoned.thread.interrupt();
		else if (!abandoned.result.isCompletedExceptionally()) abandoned.result.join().close();
	}

	@Override
	public void tick() {
		if (cancel != null && ++cancelTicks == DOUBLE_CLICK) cancel.active = true;
		if (joinAtOnce) {
			join();
			return;
		}
		if (attempt == null) return;
		if (!attempt.result.isDone()) {
			if (attempt.review != null) read(attempt);
			else if (attempt.waiting != waitingShown) rebuildWidgets();
			return;
		}
		Attempt done = attempt;
		attempt = null;
		try {
			GuestGate gate = done.result.join();
			Sharing.LOGGER.info("Rejoindre : relié à l'hôte en {} s", Sharing.seconds(done.since));
			if (done.blocksDiffer) Toasts.show(minecraft, Text.PORTCRAFT.get(), ModText.BLOCKS_WARNING.get());
			enter(gate, done.invite);
		} catch (CompletionException e) {
			PortcraftException.Reason reason = e.getCause() instanceof PortcraftException known
					? known.reason() : PortcraftException.Reason.NETWORK;
			Sharing.LOGGER.info("Rejoindre : échec {} après {} s", reason, Sharing.seconds(done.since));
			// Quand l'ami renonce lui-même, la tentative est déjà oubliée : ce refus-là vient de review, sans écran.
			show(reason == PortcraftException.Reason.DECLINED ? Text.OTHER_VERSION.get(done.invite.gameVersion(), Sharing.gameVersion())
					: Text.of(reason).get());
		}
	}

	private void enter(GuestGate gate, Invite invite) {
		if (minecraft.level != null) {
			gate.close();
			show(ServerText.LEAVE_GAME_FIRST.get());
			return;
		}
		if (lastGate != null) lastGate.close();
		lastGate = gate;
		portcraftPort = gate.port();
		// Un nom et une adresse propres à ce monde, les mêmes à chaque partie : c'est d'après eux que des mods comme JEI,
		// Xaero's Minimap ou Distant Horizons rangent ce qu'ils gardent d'un serveur.
		// « LAN » est exact : pour Minecraft, c'est un monde solo ouvert, et non un serveur dédié.
		joined = new ServerData("Portcraft " + invite.world(), invite.label(), ServerData.Type.LAN);
		ConnectScreen.startConnecting(parent, minecraft, ServerAddress.parseString("127.0.0.1:" + portcraftPort), joined, false, null);
	}

	/** Le jeu appelle ceci dès qu'un autre écran s'ouvre, y compris celui qui montre la fiche de l'hôte. */
	@Override
	public void removed() {
		if (attempt == null || !attempt.reading) abandon();
	}
}
