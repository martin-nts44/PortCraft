package portcraft.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.MutableComponent;
import portcraft.server.Modrinth;
import portcraft.server.Modrinth.Project;
import portcraft.server.Modrinth.Results;
import portcraft.server.SavedServer;
import portcraft.server.ServerException;

/** Chercher un plugin ou un mod dans le catalogue de Modrinth. Champ vide : des idées pour jouer entre amis. */
final class CatalogScreen extends PagedScreen {
	private static final int LEAST_ROWS = 5;
	private static final int ENTRY = 308;
	private static final int MAX_QUERY = 64;
	/** Plusieurs pages d'écran par demande : le site limite leur nombre. */
	private static final int BATCH = 24;

	private final AddonsScreen list;
	private final SavedServer server;

	private String typed = "";
	private EditBox field;
	/** Ce qui est cherché en ce moment, et non ce qui est en train d'être tapé. */
	private String query = "";
	private final List<Project> found = new ArrayList<>();
	private int total;
	private int asked;
	private boolean ideas;
	/** La réponse attendue. Une nouvelle recherche la remplace, et l'ancienne est alors ignorée. */
	private CompletableFuture<Answer> answer;
	private MutableComponent problem;

	private record Answer(boolean ideas, Results results) {
	}

	CatalogScreen(AddonsScreen list) {
		super((list.plugins() ? AddonText.PLUGINS_FOUND : AddonText.MODS_FOUND).get(), list);
		this.list = list;
		this.server = list.server();
		load();
	}

	@Override
	protected void fill() {
		int cursor = field == null ? typed.length() : field.getCursorPosition();
		field = new EnterField(font, 232, 20, AddonText.SEARCH_FIELD.get(), this::search);
		field.setMaxLength(MAX_QUERY);
		field.setHint(AddonText.SEARCH_FIELD.get().withStyle(ChatFormatting.DARK_GRAY));
		field.setValue(typed);
		field.moveCursorTo(cursor, false);
		field.setResponder(value -> typed = value);
		row(field, button(AddonText.SEARCH.get(), 72, this::search));

		List<Project> all = all();
		int perPage = AddonsScreen.rows(LEAST_ROWS, height);
		List<Project> page = pageOf(all, perPage);
		if (page.contains(null) && answer == null && problem == null) load();
		// Une page déjà complète n'a que faire d'une panne sur la suivante, et n'aurait pas la place de la montrer.
		if (problem != null && (found.isEmpty() || page.contains(null))) {
			text(problem.withStyle(ChatFormatting.RED));
			button(Text.TRY_AGAIN.get(), () -> {
				load();
				rebuildWidgets();
			});
		} else {
			text(heading());
		}
		for (Project project : page) if (project != null) entry(project);
		pageButtons(all, perPage);
		button(Text.BACK.get(), this::onClose);
	}

	private MutableComponent heading() {
		if (answer != null) return AddonText.SEARCHING.get().withStyle(ChatFormatting.GRAY);
		if (found.isEmpty()) return AddonText.NOTHING_FOUND.get(server.gameVersion());
		if (ideas) return AddonText.IDEAS.get();
		if (query.isEmpty()) return AddonText.MOST_DOWNLOADED.get();
		return total == 1 ? AddonText.ONE_RESULT.get() : AddonText.RESULTS.get(total);
	}

	private void entry(Project project) {
		boolean here = list.has(project);
		MutableComponent label = Text.literal(AddonText.clean(project.title(), 28)).withStyle(here ? ChatFormatting.GREEN : ChatFormatting.WHITE);
		if (here) label.append(" (" + AddonText.INSTALLED_MARK.get().getString() + ")");
		// Sans réseau, le catalogue n'a donné ni auteur ni téléchargements.
		if (!project.author().isEmpty()) {
			label.append(Text.literal(" - " + AddonText.clean(project.author(), 16) + " - " + AddonText.count(project.downloads())).withStyle(ChatFormatting.GRAY));
		}
		Button entry = button(label, ENTRY, () -> go(new ProjectScreen(this, list, project)));
		entry.setTooltip(Tooltip.create(Text.literal(AddonText.describe(project))));
		row(entry);
	}

	/** Tous les résultats, avec {@code null} pour ceux qui ne sont pas encore arrivés : le nombre de pages est ainsi connu tout de suite. */
	private List<Project> all() {
		List<Project> all = new ArrayList<>(found);
		all.addAll(Collections.nCopies(Math.max(0, total - found.size()), null));
		return all;
	}

	private void search() {
		query = typed.strip();
		found.clear();
		total = 0;
		asked = 0;
		firstPage();
		load();
		rebuildWidgets();
	}

	/** Demande la suite des résultats, hors du fil du jeu. */
	private void load() {
		problem = null;
		String text = query;
		int from = asked;
		answer = LocalServers.later(() -> {
			try {
				List<Project> picked = text.isEmpty() && from == 0 ? Modrinth.suggestions(server) : List.of();
				return picked.isEmpty() ? new Answer(false, Modrinth.search(text, server, from, BATCH)) : new Answer(true, new Results(picked, picked.size()));
			} catch (ServerException e) {
				throw new CompletionException(e);
			}
		});
	}

	private void take() {
		CompletableFuture<Answer> done = answer;
		answer = null;
		try {
			Results results = done.join().results;
			ideas = done.join().ideas;
			found.addAll(results.projects());
			asked += BATCH;
			// Le site peut annoncer plus de résultats qu'il n'en donne.
			boolean end = ideas || results.projects().isEmpty() || asked >= results.total();
			total = end ? found.size() : Math.max(found.size(), results.total());
		} catch (CompletionException e) {
			ServerException.Reason reason = e.getCause() instanceof ServerException known ? known.reason() : ServerException.Reason.NETWORK;
			Sharing.LOGGER.warn("Catalogue : échec {}", reason, e.getCause());
			// Un chargeur de mods que le site ne connaît pas, par exemple.
			problem = reason == ServerException.Reason.NOT_AVAILABLE ? AddonText.NOT_IN_CATALOG.get() : ServerText.of(reason).get();
		}
	}

	/** Le champ reste prêt à taper, même quand des résultats arrivent. */
	@Override
	protected void setInitialFocus() {
		setInitialFocus(field);
	}

	@Override
	public void tick() {
		if (answer == null || !answer.isDone()) return;
		take();
		rebuildWidgets();
	}
}
