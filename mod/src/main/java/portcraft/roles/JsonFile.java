package portcraft.roles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import portcraft.core.Replace;

/** Un petit fichier JSON. Un contenu illisible est mis de côté, jamais écrasé. */
public final class JsonFile {
	private static final Logger LOGGER = LoggerFactory.getLogger("Portcraft");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

	private final Path path;
	/** Vrai si un fichier abîmé n'a pas pu être mis de côté : mieux vaut ne rien enregistrer que l'effacer. */
	private boolean untouchable;

	public JsonFile(Path path) {
		this.path = path;
	}

	/** Lit le fichier s'il existe. Renvoie faux s'il était abîmé ; l'appelant garde alors ses valeurs par défaut. */
	public boolean read(Consumer<JsonObject> parser) {
		if (!Files.exists(path)) return true;
		try {
			parser.accept(JsonParser.parseString(Files.readString(path)).getAsJsonObject());
			return true;
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("{} est illisible, les valeurs par défaut sont utilisées", path.getFileName(), e);
			setAside();
			return false;
		}
	}

	private void setAside() {
		Path aside = path.resolveSibling(path.getFileName() + ".abime-" + LocalDateTime.now().format(STAMP));
		try {
			for (int i = 2; Files.exists(aside); i++) aside = aside.resolveSibling(aside.getFileName() + "-" + i);
			Files.move(path, aside);
			LOGGER.warn("L'ancien fichier est conservé sous le nom {}", aside.getFileName());
		} catch (IOException e) {
			untouchable = true;
			LOGGER.warn("{} n'a pas pu être mis de côté : rien n'y sera enregistré", path.getFileName(), e);
		}
	}

	/** Écrit à côté puis remplace d'un coup : une coupure ne laisse jamais un fichier à moitié écrit. */
	public void write(JsonObject content) {
		if (untouchable) return;
		Path partial = null;
		try {
			Path directory = path.toAbsolutePath().getParent();
			Files.createDirectories(directory);
			partial = Files.createTempFile(directory, path.getFileName().toString(), ".part");
			Files.write(partial, GSON.toJson(content).getBytes(StandardCharsets.UTF_8));
			Replace.move(partial, path);
		} catch (IOException e) {
			LOGGER.warn("{} n'a pas pu être enregistré", path.getFileName(), e);
			if (partial != null) {
				try {
					Files.deleteIfExists(partial);
				} catch (IOException ignored) {
					// Un fichier temporaire de trop ne gêne rien.
				}
			}
		}
	}
}
