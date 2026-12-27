package portcraft.roles;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

import portcraft.core.Doorman;
import portcraft.core.Guest;

/**
 * Les invités d'un serveur séparé : qui est venu, qui est banni, qui attend une réponse. Rangés dans le dossier du serveur.
 * Leurs droits en jeu ne passent pas par ici, car les rôles de Portcraft n'agissent que dans un monde solo.
 * Utilisable depuis n'importe quel fil.
 */
public final class Visitors {
	private static final String FILE = "portcraft.json";

	private final PlayerBook book;

	/** Relit le dossier. Pendant un partage, il ne faut employer que l'instance de ce partage : c'est elle qui garde la porte. */
	public Visitors(Path directory) {
		book = new PlayerBook(directory.resolve(FILE), Settings.book());
	}

	/** Tous ceux qui sont déjà entrés sur ce serveur par Portcraft. */
	public List<Known> known(Predicate<String> online) {
		return book.known(online);
	}

	/** Ceux qui attendent que l'hôte les laisse entrer, du plus ancien au plus récent. */
	public List<Guest> requests() {
		return book.requests();
	}

	/** Laisse entrer, cette fois et les suivantes. */
	public void accept(Guest guest) {
		book.accept(guest);
	}

	/** Refuse pour cette fois : la personne pourra redemander. */
	public void refuse(Guest guest) {
		book.refuse(guest);
	}

	/** Interdit ou permet de revenir, sous quelque pseudo que ce soit. Ne coupe pas une partie en cours. */
	public void ban(String id, boolean banned) {
		book.setBanned(id, banned);
	}

	/** Cette personne sera traitée comme un nouveau. */
	public void forget(String id) {
		book.forget(id);
	}

	/** Change à chaque modification : un écran sait ainsi quand se redessiner. */
	public int version() {
		return book.version();
	}

	/** L'identifiant de ce serveur, à donner au partage. Voir {@link portcraft.core.Invite#world()}. */
	public String world() {
		return book.world();
	}

	/**
	 * Décide qui entre, avec les mêmes réglages que pour un monde solo. Un serveur donne les droits à un pseudo, et certains ne
	 * vérifient pas les comptes : personne ne peut donc prendre celui de l'hôte, et un ami connu qui en change est annoncé
	 * comme un nouveau.
	 */
	public Doorman doorman(String host) {
		return guest -> {
			if (guest.name().equalsIgnoreCase(host)) return CompletableFuture.completedFuture(Doorman.Answer.REFUSE);
			if (renamed(guest)) book.forget(guest.id());
			CompletableFuture<Doorman.Answer> answer = book.ask(guest);
			// Rien d'autre ne signalera son arrivée : le jeu de l'hôte ne voit pas ce qui se passe dans un autre programme.
			if (answer.getNow(null) == Doorman.Answer.ACCEPT) book.arrived(guest.id(), guest.name());
			return answer;
		};
	}

	private boolean renamed(Guest guest) {
		return !book.banned(guest.id())
				&& book.known(id -> false).stream().anyMatch(known -> known.id().equals(guest.id()) && !known.name().equals(guest.name()));
	}
}
