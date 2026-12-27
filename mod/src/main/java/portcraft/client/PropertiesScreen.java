package portcraft.client;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import portcraft.server.Property;
import portcraft.server.Property.Category;
import portcraft.server.SavedServer;

/** Les réglages d'un serveur, rangés par catégorie : tout ce que contient son server.properties. */
public final class PropertiesScreen extends PropertyScreen {
	private static final int CELL = 152;
	private static final int FIELD = 232;
	private static final int FIELD_BUTTON = 72;
	private static final int LONGEST_SEARCH = 40;

	private String search = "";

	public PropertiesScreen(Screen parent, SavedServer server) {
		super(PropertyText.TITLE.get(Text.safe(server.name())), parent, new PropertyEditor(server));
	}

	@Override
	public void added() {
		editor.refresh();
	}

	@Override
	protected void content() {
		if (!remark() && !editor.ready()) text(ServerText.PICK_READING.get().withStyle(ChatFormatting.GRAY));
		if (editor.ready()) {
			searchRow();
			categories();
		}
		Button file = button(PropertyText.OPEN_FILE.get(), CELL, this::openFile);
		file.active = editor.hasFile();
		file.setTooltip(Tooltip.create((file.active ? PropertyText.OPEN_FILE_HELP : PropertyText.NO_FILE).get()));
		row(file, button(Text.BACK.get(), CELL, this::onClose));
	}

	private void searchRow() {
		Button find = button(PropertyText.SEARCH.get(), FIELD_BUTTON, this::search);
		find.active = !search.isBlank();
		EditBox field = new EnterField(font, FIELD, 20, PropertyText.SEARCH_HINT.get(), this::search);
		field.setMaxLength(LONGEST_SEARCH);
		field.setHint(PropertyText.SEARCH_HINT.get().withStyle(ChatFormatting.DARK_GRAY));
		field.setValue(search);
		field.setResponder(value -> {
			search = value;
			find.active = !value.isBlank();
		});
		row(field, find);
	}

	private void categories() {
		List<Button> all = new ArrayList<>();
		all.add(open(PropertyText.USEFUL.get(), PropertiesScreen::useful));
		all.add(open(PropertyText.EVERYTHING.get(), UnaryOperator.identity()));
		for (Category category : Category.values()) {
			UnaryOperator<List<Property>> inside = known -> known.stream().filter(property -> property.category() == category).toList();
			List<Property> there = inside.apply(editor.properties());
			if (there.isEmpty()) continue;
			Button button = open(PropertyText.of(category).get(), inside);
			String toCheck = there.stream().filter(editor::worrying).map(property -> PropertyText.pick(property.label()).getString())
					.collect(Collectors.joining(", "));
			if (!toCheck.isEmpty()) {
				button.setMessage(PropertyText.of(category).get().withStyle(ChatFormatting.YELLOW));
				button.setTooltip(Tooltip.create(PropertyText.TO_CHECK.get(toCheck)));
			}
			all.add(button);
		}
		for (int i = 0; i < all.size(); i += 2) {
			if (i + 1 < all.size()) row(all.get(i), all.get(i + 1));
			else row(all.get(i));
		}
	}

	private Button open(Component name, UnaryOperator<List<Property>> choice) {
		return button(name, CELL, () -> go(new PropertyListScreen(this, name, editor, choice)));
	}

	private static List<Property> useful(List<Property> known) {
		return known.stream().filter(property -> Property.USEFUL.contains(property.key()))
				.sorted(Comparator.comparing(property -> Property.USEFUL.indexOf(property.key()))).toList();
	}

	private void search() {
		String query = search.strip();
		if (query.isEmpty() || !editor.ready()) return;
		go(new PropertyListScreen(this, PropertyText.SEARCH_RESULT.get(query), editor, known -> Property.search(known, query)));
	}

	/** Dans un éditeur de texte : le système ne sait pas toujours avec quoi ouvrir un fichier « .properties ». */
	private void openFile() {
		editor.watch();
		Path file = editor.path();
		String system = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		List<String> program = system.startsWith("windows") ? List.of("notepad.exe", file.toString())
				: system.startsWith("mac") ? List.of("open", "-t", file.toString()) : null;
		if (program == null) {
			Folders.open(file);
			return;
		}
		Thread.ofPlatform().daemon().name("portcraft-editeur").start(() -> {
			try {
				new ProcessBuilder(program).start();
			} catch (IOException e) {
				Sharing.LOGGER.warn("Réglages : pas d'éditeur de texte", e);
				minecraft.execute(() -> Folders.open(file));
			}
		});
	}
}
