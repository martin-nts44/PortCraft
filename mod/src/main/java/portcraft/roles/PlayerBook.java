package portcraft.roles;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import portcraft.core.Doorman;
import portcraft.core.Guest;
import portcraft.core.Invite;

/** Les joueurs déjà venus dans un monde, et ceux qui attendent devant la porte. */
final class PlayerBook implements Doorman {
	/** Au-delà, les demandes suivantes sont refusées : une liste plus longue serait illisible. */
	static final int MAX_REQUESTS = 20;

	private static final int FORMAT = 1;

	private final JsonFile file;
	private final RoleBook roles;
	private final Map<String, Entry> entries = new LinkedHashMap<>();
	private final Map<String, Request> requests = new LinkedHashMap<>();
	private final AtomicInteger version = new AtomicInteger();
	/** Voir {@link Invite#world()}. {@code null} tant que le monde n'a jamais été partagé. */
	private String world;

	private static final class Entry {
		String name;
		String roleId;
		boolean banned;
		/** Vrai si un rôle lui a imposé un mode de jeu, à défaire quand il en change. */
		boolean modeImposed;
	}

	private record Request(Guest guest, CompletableFuture<Answer> answer) {
	}

	PlayerBook(Path path, RoleBook roles) {
		this.roles = roles;
		file = new JsonFile(path);
		if (!file.read(this::parse)) {
			entries.clear();
			world = null;
		}
	}

	/** Choisi au premier partage, puis gardé dans la sauvegarde. */
	synchronized String world() {
		if (world == null) {
			world = Invite.newWorld();
			write();
		}
		return world;
	}

	int version() {
		return version.get();
	}

	void changed() {
		version.incrementAndGet();
	}

	// ---- Entrée ----

	@Override
	public CompletableFuture<Answer> ask(Guest guest) {
		CompletableFuture<Answer> answer = new CompletableFuture<>();
		Request replaced;
		synchronized (this) {
			Entry entry = entries.get(guest.id());
			if (entry != null) return CompletableFuture.completedFuture(entry.banned ? Answer.BANNED : Answer.ACCEPT);
			if (!roles.askBeforeEntry()) return CompletableFuture.completedFuture(Answer.ACCEPT);
			if (requests.size() >= MAX_REQUESTS && !requests.containsKey(guest.id())) {
				return CompletableFuture.completedFuture(Answer.REFUSE);
			}
			// Remise en fin de liste : c'est une nouvelle demande.
			replaced = requests.remove(guest.id());
			requests.put(guest.id(), new Request(guest, answer));
		}
		if (replaced != null) replaced.answer.complete(Answer.REFUSE);
		changed();
		// Couvre aussi l'annulation par le cœur, quand l'ami s'en va.
		answer.whenComplete((result, error) -> {
			if (removeRequest(guest.id(), request -> request.answer == answer) != null) changed();
		});
		return answer;
	}

	synchronized List<Guest> requests() {
		return requests.values().stream().map(Request::guest).toList();
	}

	void accept(Guest guest) {
		Request request = removeRequest(guest.id(), any -> true);
		if (request == null) return;
		arrived(guest.id(), guest.name());
		request.answer.complete(Answer.ACCEPT);
	}

	void refuse(Guest guest) {
		Request request = removeRequest(guest.id(), any -> true);
		if (request == null) return;
		changed();
		request.answer.complete(Answer.REFUSE);
	}

	private synchronized Request removeRequest(String id, Predicate<Request> condition) {
		Request request = requests.get(id);
		if (request == null || !condition.test(request)) return null;
		return requests.remove(id);
	}

	// ---- Joueurs connus ----

	/** Retient un joueur qui entre. Son rôle est celui des nouveaux s'il n'était jamais venu. */
	synchronized void arrived(String id, String name) {
		Entry entry = entries.get(id);
		if (entry == null) {
			entry = new Entry();
			entry.roleId = roles.newcomerRole().id();
			entries.put(id, entry);
		} else if (name.equals(entry.name)) {
			changed();
			return;
		}
		entry.name = name;
		write();
	}

	synchronized List<Known> known(Predicate<String> online) {
		List<Known> all = new ArrayList<>();
		entries.forEach((id, entry) -> all.add(new Known(id, entry.name, entry.roleId, entry.banned, online.test(id))));
		return all;
	}

	synchronized Role role(String id) {
		Entry entry = entries.get(id);
		return entry == null ? roles.newcomerRole() : roles.role(entry.roleId);
	}

	synchronized boolean banned(String id) {
		Entry entry = entries.get(id);
		return entry != null && entry.banned;
	}

	synchronized boolean setRole(String id, String roleId) {
		Entry entry = entries.get(id);
		if (entry == null || entry.roleId.equals(roleId)) return false;
		entry.roleId = roleId;
		write();
		return true;
	}

	synchronized boolean setBanned(String id, boolean banned) {
		Entry entry = entries.get(id);
		if (entry == null || entry.banned == banned) return false;
		entry.banned = banned;
		write();
		return true;
	}

	synchronized void forget(String id) {
		if (entries.remove(id) != null) write();
	}

	synchronized boolean modeImposed(String id) {
		Entry entry = entries.get(id);
		return entry != null && entry.modeImposed;
	}

	synchronized void modeImposed(String id, boolean imposed) {
		Entry entry = entries.get(id);
		if (entry == null || entry.modeImposed == imposed) return;
		entry.modeImposed = imposed;
		write();
	}

	private void parse(JsonObject json) {
		if (json.get("format").getAsInt() != FORMAT) throw new IllegalArgumentException("format inconnu");
		// Absent des fichiers écrits avant la version 1.2.0.
		String saved = json.has("world") ? json.get("world").getAsString() : null;
		if (Invite.validWorld(saved)) world = saved;
		for (Map.Entry<String, JsonElement> player : json.getAsJsonObject("players").entrySet()) {
			JsonObject content = player.getValue().getAsJsonObject();
			Entry entry = new Entry();
			entry.name = content.get("name").getAsString();
			entry.roleId = content.get("role").getAsString();
			entry.banned = content.get("banned").getAsBoolean();
			entry.modeImposed = content.get("modeImposed").getAsBoolean();
			entries.put(player.getKey(), entry);
		}
	}

	private void write() {
		JsonObject players = new JsonObject();
		entries.forEach((id, entry) -> {
			JsonObject content = new JsonObject();
			content.addProperty("name", entry.name);
			content.addProperty("role", entry.roleId);
			content.addProperty("banned", entry.banned);
			content.addProperty("modeImposed", entry.modeImposed);
			players.add(id, content);
		});
		JsonObject json = new JsonObject();
		json.addProperty("format", FORMAT);
		if (world != null) json.addProperty("world", world);
		json.add("players", players);
		file.write(json);
		changed();
	}
}
