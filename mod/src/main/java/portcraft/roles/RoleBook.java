package portcraft.roles;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Les rôles créés par l'hôte et ses réglages d'accueil, enregistrés à chaque changement. */
final class RoleBook {
	private static final int FORMAT = 1;

	private final JsonFile file;
	private final List<Role> custom = new ArrayList<>();
	private String newcomerId = Role.PLAYER.id();
	private boolean ask = true;
	private boolean update = true;

	RoleBook(Path path) {
		file = new JsonFile(path);
		if (!file.read(this::parse)) {
			custom.clear();
			newcomerId = Role.PLAYER.id();
			ask = true;
			update = true;
		}
	}

	synchronized List<Role> roles() {
		List<Role> all = new ArrayList<>(Role.BUILT_IN);
		all.addAll(custom);
		return Collections.unmodifiableList(all);
	}

	synchronized Role role(String id) {
		Role found = find(id);
		return found != null ? found : newcomerRole();
	}

	synchronized Role newcomerRole() {
		Role found = find(newcomerId);
		return found != null ? found : Role.PLAYER;
	}

	synchronized void newcomerRole(String id) {
		if (find(id) == null || id.equals(newcomerId)) return;
		newcomerId = id;
		write();
	}

	synchronized boolean askBeforeEntry() {
		return ask;
	}

	synchronized void askBeforeEntry(boolean value) {
		if (ask == value) return;
		ask = value;
		write();
	}

	synchronized boolean updateAlone() {
		return update;
	}

	synchronized void updateAlone(boolean value) {
		if (update == value) return;
		update = value;
		write();
	}

	synchronized Role create(String name) {
		String id;
		do {
			id = "role-" + UUID.randomUUID().toString().substring(0, 8);
		} while (find(id) != null);
		Role role = new Role(id, cleanName(name), Role.PLAYER.mode(), Role.PLAYER.permissions());
		custom.add(role);
		write();
		return role;
	}

	synchronized void save(Role role) {
		if (role.builtIn()) return;
		Role clean = role.withName(cleanName(role.name()));
		for (int i = 0; i < custom.size(); i++) {
			if (!custom.get(i).id().equals(clean.id())) continue;
			if (custom.get(i).equals(clean)) return;
			custom.set(i, clean);
			write();
			return;
		}
		custom.add(clean);
		write();
	}

	synchronized void delete(String id) {
		if (!custom.removeIf(role -> role.id().equals(id))) return;
		if (newcomerId.equals(id)) newcomerId = Role.PLAYER.id();
		write();
	}

	private Role find(String id) {
		for (Role role : Role.BUILT_IN) if (role.id().equals(id)) return role;
		for (Role role : custom) if (role.id().equals(id)) return role;
		return null;
	}

	/** Un nom court, sans code de couleur ni caractère invisible. */
	private static String cleanName(String name) {
		String clean = name.codePoints().filter(c -> c != '§' && !Character.isISOControl(c))
				.collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString().strip();
		if (clean.length() > Role.MAX_NAME) clean = clean.substring(0, Role.MAX_NAME).strip();
		return clean.isEmpty() ? "?" : clean;
	}

	private void parse(JsonObject json) {
		if (json.get("format").getAsInt() != FORMAT) throw new IllegalArgumentException("format inconnu");
		ask = json.get("askBeforeEntry").getAsBoolean();
		newcomerId = json.get("newcomerRole").getAsString();
		// Absent des fichiers écrits avant la 1.5.0.
		update = !json.has("updateAlone") || json.get("updateAlone").getAsBoolean();
		for (JsonElement element : json.getAsJsonArray("roles")) {
			JsonObject entry = element.getAsJsonObject();
			EnumSet<Permission> permissions = EnumSet.noneOf(Permission.class);
			for (JsonElement permission : entry.getAsJsonArray("permissions")) permissions.add(Permission.valueOf(permission.getAsString()));
			Role role = new Role(entry.get("id").getAsString(), cleanName(entry.get("name").getAsString()),
					Mode.valueOf(entry.get("mode").getAsString()), permissions);
			if (find(role.id()) != null) throw new IllegalArgumentException("rôle en double");
			custom.add(role);
		}
	}

	private void write() {
		JsonObject json = new JsonObject();
		json.addProperty("format", FORMAT);
		json.addProperty("askBeforeEntry", ask);
		json.addProperty("newcomerRole", newcomerId);
		json.addProperty("updateAlone", update);
		JsonArray roles = new JsonArray();
		for (Role role : custom) {
			JsonObject entry = new JsonObject();
			entry.addProperty("id", role.id());
			entry.addProperty("name", role.name());
			entry.addProperty("mode", role.mode().name());
			JsonArray permissions = new JsonArray();
			for (Permission permission : role.permissions()) permissions.add(permission.name());
			entry.add("permissions", permissions);
			roles.add(entry);
		}
		json.add("roles", roles);
		file.write(json);
	}
}
