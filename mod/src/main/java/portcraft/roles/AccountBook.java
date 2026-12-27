package portcraft.roles;

import java.nio.file.Path;
import java.util.UUID;
import java.util.function.ToLongFunction;

import portcraft.core.Accounts;

/**
 * Les {@link Accounts} d'un monde, gardés dans sa sauvegarde. À part de {@link PlayerBook} : une version plus ancienne de Portcraft réécrit
 * ce livre sans ce qu'elle ne connaît pas. Utilisable depuis n'importe quel fil.
 */
final class AccountBook {
	private final JsonFile file;
	private Accounts accounts = new Accounts();

	AccountBook(Path path) {
		file = new JsonFile(path);
		file.read(json -> accounts = Accounts.of(json));
	}

	synchronized UUID choose(String key, String name, UUID given, ToLongFunction<UUID> playTime) {
		return accounts.choose(key, name, given, playTime);
	}

	synchronized boolean reserved(String key, String name, UUID given) {
		return accounts.reserved(key, name, given);
	}

	synchronized void arrived(String key, String name, UUID given, UUID account) {
		if (accounts.arrived(key, name, given, account)) write();
	}

	synchronized void forget(String key) {
		if (accounts.forget(key)) write();
	}

	private void write() {
		file.write(accounts.json());
	}
}
