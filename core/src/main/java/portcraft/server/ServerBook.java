package portcraft.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import portcraft.core.Replace;

/** La liste des serveurs du joueur, enregistrée à chaque changement. Utilisable depuis n'importe quel fil. */
public final class ServerBook {
	private static final int FORMAT = 1;

	private final Path file;
	private final List<SavedServer> servers = new ArrayList<>();
	/** Vrai si un fichier illisible n'a pas pu être mis de côté : mieux vaut ne rien enregistrer que l'effacer. */
	private boolean untouchable;
	private Path damaged;

	public ServerBook(Path file) {
		this.file = file;
		read();
	}

	/** Où est gardée une liste qui n'a pas pu être lue à l'ouverture du jeu, ou {@code null} si tout allait bien. À dire au joueur. */
	public Path damaged() {
		return damaged;
	}

	/** Dans l'ordre d'ajout. */
	public synchronized List<SavedServer> all() {
		return List.copyOf(servers);
	}

	/** {@code null} s'il a été retiré de la liste. */
	public synchronized SavedServer get(String id) {
		return servers.stream().filter(server -> server.id().equals(id)).findFirst().orElse(null);
	}

	/** Le serveur déjà présent dans ce dossier, ou {@code null}. */
	public synchronized SavedServer in(Path directory) {
		Path wanted = directory.toAbsolutePath().normalize();
		return servers.stream().filter(server -> server.directory().equals(wanted)).findFirst().orElse(null);
	}

	/** Ajoute un serveur ; s'il y est déjà, met sa fiche à jour en gardant son nom et sa mémoire. */
	public synchronized SavedServer add(String name, Found found, int memoryMb, boolean created) throws IOException {
		Found placed = new Found(found.directory().toAbsolutePath().normalize(), found.launch(), found.kind(), found.brand(), found.gameVersion());
		SavedServer known = in(placed.directory());
		SavedServer server = known != null ? known.with(placed)
				: new SavedServer(UUID.randomUUID().toString(), clean(name), placed.directory(), placed.launch(), placed.kind(), placed.brand(),
						placed.gameVersion(), memoryMb, created);
		save(server);
		return server;
	}

	/** Enregistre une fiche modifiée, ou l'ajoute. */
	public synchronized void save(SavedServer server) throws IOException {
		for (int i = 0; i < servers.size(); i++) {
			if (servers.get(i).id().equals(server.id())) {
				servers.set(i, server);
				write();
				return;
			}
		}
		servers.add(server);
		write();
	}

	/** Retire de la liste. Le dossier du serveur, lui, n'est jamais touché. */
	public synchronized void remove(String id) throws IOException {
		if (servers.removeIf(server -> server.id().equals(id))) write();
	}

	/** Oublie ce dossier sans rien enregistrer : son ajout n'a pas pu s'écrire, et il n'existe plus. */
	synchronized void drop(Path directory) {
		Path wanted = directory.toAbsolutePath().normalize();
		servers.removeIf(server -> server.directory().equals(wanted));
	}

	private static String clean(String name) {
		String text = name.replaceAll("[\\p{C}§]", "").strip();
		if (text.isEmpty()) text = "Serveur";
		return text.length() > SavedServer.MAX_NAME ? text.substring(0, SavedServer.MAX_NAME).strip() : text;
	}

	private void read() {
		if (!Files.exists(file)) return;
		try {
			JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
			if (json.get("format").getAsInt() != FORMAT) throw new IllegalArgumentException("format inconnu");
			for (JsonElement element : json.getAsJsonArray("servers")) servers.add(parse(element.getAsJsonObject()));
		} catch (IOException | RuntimeException e) {
			servers.clear();
			setAside();
		}
	}

	/** Un fichier abîmé est gardé à côté : la liste repart vide, mais rien n'est perdu. */
	private void setAside() {
		try {
			Path aside = file.resolveSibling(file.getFileName() + ".abime-" + System.currentTimeMillis());
			Files.move(file, aside);
			damaged = aside;
		} catch (IOException e) {
			untouchable = true;
			damaged = file;
		}
	}

	private static SavedServer parse(JsonObject json) throws InvalidPathException {
		JsonElement version = json.get("gameVersion");
		return new SavedServer(json.get("id").getAsString(), clean(json.get("name").getAsString()), Path.of(json.get("directory").getAsString()),
				new Launch(texts(json.getAsJsonArray("jvm")), texts(json.getAsJsonArray("program"))), ServerKind.valueOf(json.get("kind").getAsString()),
				json.get("brand").getAsString(), version == null || version.isJsonNull() ? null : version.getAsString(),
				Math.max(Memory.LEAST, json.get("memoryMb").getAsInt()), json.get("created").getAsBoolean());
	}

	private static List<String> texts(JsonArray array) {
		List<String> all = new ArrayList<>();
		for (JsonElement element : array) all.add(element.getAsString());
		return all;
	}

	private static JsonArray array(List<String> texts) {
		JsonArray array = new JsonArray();
		texts.forEach(array::add);
		return array;
	}

	private void write() throws IOException {
		if (untouchable) throw new IOException(file + " n'a pas pu être remplacé");
		JsonArray all = new JsonArray();
		for (SavedServer server : servers) {
			JsonObject json = new JsonObject();
			json.addProperty("id", server.id());
			json.addProperty("name", server.name());
			json.addProperty("directory", server.directory().toString());
			json.add("jvm", array(server.launch().jvm()));
			json.add("program", array(server.launch().program()));
			json.addProperty("kind", server.kind().name());
			json.addProperty("brand", server.brand());
			json.addProperty("gameVersion", server.gameVersion());
			json.addProperty("memoryMb", server.memoryMb());
			json.addProperty("created", server.created());
			all.add(json);
		}
		JsonObject json = new JsonObject();
		json.addProperty("format", FORMAT);
		json.add("servers", all);
		replace(file, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json).getBytes(StandardCharsets.UTF_8));
	}

	/** Écrit à côté puis remplace d'un coup : une coupure ne laisse jamais un fichier à moitié écrit. */
	static void replace(Path wanted, byte[] content) throws IOException {
		// Un lien reste un lien : c'est le fichier au bout qui change.
		Path file = Files.exists(wanted) ? wanted.toRealPath() : wanted;
		Path directory = file.toAbsolutePath().getParent();
		Files.createDirectories(directory);
		Path partial = Files.createTempFile(directory, file.getFileName().toString(), ".part");
		try {
			Files.write(partial, content);
			// Sous Linux et macOS, un fichier temporaire n'est lisible que par son auteur.
			if (Files.exists(file) && Files.getFileStore(file).supportsFileAttributeView(PosixFileAttributeView.class)) {
				Files.setPosixFilePermissions(partial, Files.getPosixFilePermissions(file));
			}
			Replace.move(partial, file);
		} finally {
			Files.deleteIfExists(partial);
		}
	}
}
