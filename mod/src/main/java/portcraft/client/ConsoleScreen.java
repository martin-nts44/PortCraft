package portcraft.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.MutableComponent;
import portcraft.server.RunningServer;
import portcraft.server.SavedServer;

/**
 * La console du serveur : ses dernières lignes, et un champ pour lui envoyer une commande. Les adresses IP n'y paraissent pas : le
 * joueur diffuse peut-être son écran. Rien n'est reconstruit quand une ligne arrive, pour ne pas gêner la frappe.
 */
final class ConsoleScreen extends ColumnScreen {
	private static final int MAX_WIDTH = 640;
	private static final int BUTTON = 20;
	private static final int WORD = 72;
	/** Le titre, deux lignes de boutons, les marges et les écarts. */
	private static final int AROUND = 80;
	private static final int MAX_COMMAND = 256;
	/** L'heure et l'origine, que Minecraft écrit devant chaque ligne. */
	private static final Pattern PREFIX = Pattern.compile("^\\[[^\\[\\]]*\\d\\d:\\d\\d:\\d\\d[^\\[\\]]*](?: (?:\\[[^\\[\\]]*]|\\([^()]*\\))){0,2}:? ");

	/** Un bout de ligne qui tient dans la largeur. */
	private record Piece(String text, ChatFormatting color) {
	}

	private final SavedServer server;
	private MultiLineTextWidget console;
	private int consoleWidth;
	private int rows;
	private Button older;
	private Button newer;
	private Button send;
	private EnterField field;
	private String typed = "";
	/** 0 pour les dernières lignes, qui défilent toutes seules. Au-delà, la console est figée le temps de lire. */
	private int page;
	private List<Piece> frozen;
	private RunningServer shownRun;
	private int shownVersion;

	ConsoleScreen(Screen parent, SavedServer server) {
		super(ServerText.CONSOLE.get(), parent);
		this.server = server;
	}

	@Override
	protected void fill() {
		page = 0;
		frozen = null;
		consoleWidth = Math.min(MAX_WIDTH, width - 12);
		rows = Math.max(4, (height - AROUND) / font.lineHeight);
		console = new MultiLineTextWidget(Text.literal(""), font).setMaxWidth(consoleWidth + 8);
		older = button(Text.literal("<"), BUTTON, () -> turn(page + 1));
		newer = button(Text.literal(">"), BUTTON, () -> turn(page - 1));
		field = new EnterField(font, consoleWidth - WORD - 4, BUTTON, ServerText.CONSOLE_COMMAND.get(), this::sendTyped);
		field.setMaxLength(MAX_COMMAND);
		field.setHint(ServerText.CONSOLE_COMMAND.get().withStyle(ChatFormatting.DARK_GRAY));
		field.setValue(typed);
		field.setResponder(value -> typed = value);
		send = button(ServerText.SEND.get(), WORD, this::sendTyped);
		refresh();
		row(new Cell(console, consoleWidth));
		row(field, send);
		row(older, button(ServerText.LATEST.get(), WORD, () -> turn(0)), newer, button(Text.BACK.get(), WORD, this::onClose));
	}

	/** On ouvre la console pour écrire : le champ est prêt tout de suite. */
	@Override
	protected void setInitialFocus() {
		setInitialFocus(field);
	}

	/** La molette remonte d'une page, comme le bouton. */
	@Override
	public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
		if (vertical != 0) turn(page + (vertical > 0 ? 1 : -1));
		return true;
	}

	private void sendTyped() {
		RunningServer run = LocalServers.runOf(server);
		// Tapée comme dans le chat, une commande commence par une barre que la console ne veut pas.
		String command = typed.strip().replaceFirst("^/", "");
		if (run == null || !run.alive() || command.isEmpty()) return;
		run.send(command);
		field.setValue("");
		turn(0);
	}

	private void turn(int wanted) {
		RunningServer run = LocalServers.runOf(server);
		if (frozen == null && wanted > 0 && run != null) frozen = pieces(run.log(), Integer.MAX_VALUE);
		page = frozen == null ? 0 : Math.max(0, Math.min(wanted, (frozen.size() - 1) / rows));
		if (page == 0) frozen = null;
		refresh();
	}

	/** Remplit la console avec la page en cours. */
	private void refresh() {
		RunningServer run = LocalServers.runOf(server);
		shownRun = run;
		shownVersion = run == null ? 0 : run.logVersion();
		// Une ligne de plus que la place : elle dit s'il y a une page avant.
		List<Piece> all = frozen != null ? frozen : run == null ? List.of() : pieces(run.log(), rows + 1);
		int end = Math.max(0, all.size() - page * rows);
		List<Piece> visible = all.subList(Math.max(0, end - rows), end);
		MutableComponent text = Text.literal("");
		if (run == null) text.append(ServerText.CONSOLE_EMPTY.get().withStyle(ChatFormatting.GRAY));
		for (int i = 0; i < rows; i++) {
			if (i > 0) text.append("\n");
			// Toujours le même nombre de lignes : le reste de l'écran ne bouge pas.
			if (i < visible.size()) text.append(Text.literal(visible.get(i).text).withStyle(visible.get(i).color));
			else text.append(" ");
		}
		// Les lignes du journal sont déjà coupées à la bonne largeur, avec un peu de marge ; cette phrase-là, non.
		console.setMaxWidth(run == null ? consoleWidth : consoleWidth + 8);
		console.setMessage(text);
		older.active = end > rows;
		newer.active = page > 0;
		if (run != null && run.alive()) {
			send.active = true;
			send.setTooltip(null);
		} else {
			ServerScreen.disable(send, ServerText.START_FIRST);
		}
	}

	/** Les derniers bouts de ligne, dans l'ordre où ils se lisent. */
	private List<Piece> pieces(List<String> log, int most) {
		List<Piece> backwards = new ArrayList<>();
		for (int i = log.size() - 1; i >= 0 && backwards.size() < most; i--) {
			String line = Sharing.hideAddresses(log.get(i));
			ChatFormatting color = colorOf(line);
			List<Piece> cut = new ArrayList<>();
			while (!line.isEmpty()) {
				String head = font.plainSubstrByWidth(line, consoleWidth);
				if (head.isEmpty()) break;
				cut.add(new Piece(head, color));
				line = line.substring(head.length());
			}
			Collections.reverse(cut);
			backwards.addAll(cut);
		}
		Collections.reverse(backwards);
		return backwards;
	}

	/** D'après le niveau écrit dans le préfixe. Le détail d'une erreur n'a pas de préfixe. */
	private static ChatFormatting colorOf(String line) {
		if (!line.startsWith("[")) return ChatFormatting.GRAY;
		String prefix = line.substring(0, line.length() - message(line).length());
		if (prefix.contains("ERROR") || prefix.contains("FATAL")) return ChatFormatting.RED;
		return prefix.contains("WARN") ? ChatFormatting.YELLOW : ChatFormatting.WHITE;
	}

	/** La dernière ligne du serveur, sans son préfixe. Vide s'il n'a encore rien dit. */
	static String lastWords(RunningServer run) {
		List<String> log = run.log();
		return log.isEmpty() ? "" : message(log.get(log.size() - 1));
	}

	/** Une ligne de la console telle qu'on peut la montrer seule : sans son préfixe ni adresse. */
	static String message(String line) {
		return PREFIX.matcher(Sharing.hideAddresses(line)).replaceFirst("").strip();
	}

	@Override
	public void tick() {
		RunningServer run = LocalServers.runOf(server);
		if (run != shownRun) turn(0);
		else if (run != null && (run.logVersion() != shownVersion || run.alive() != send.active)) refresh();
	}
}
