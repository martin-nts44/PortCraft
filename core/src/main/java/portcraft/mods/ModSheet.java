package portcraft.mods;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * La fiche de l'hôte : ce que son ami doit savoir avant d'entrer. Elle décrit, sans jamais donner d'ordre ni d'adresse : c'est le jeu de
 * l'ami qui en tire ce qu'il propose. Voir {@link ModCheck}.
 *
 * @param host pseudo de l'hôte, à montrer, ou une chaîne vide
 * @param gameVersion version de Minecraft de ce monde ou de ce serveur, vide si elle est inconnue
 * @param protocol son numéro de protocole
 * @param otherProtocols les autres numéros que l'hôte sait traduire, avec ViaVersion par exemple
 * @param loader « fabric », « neoforge », « forge », ou vide pour un serveur sans mods, comme Paper
 * @param mods ceux qui comptent pour l'ami, et rien des autres
 * @param owners d'un espace de noms, ou d'une valeur d'énumération, au mod qui l'apporte
 */
public record ModSheet(Kind kind, String host, String gameVersion, int protocol, List<Integer> otherProtocols, String loader,
		String loaderVersion, List<SheetMod> mods, Map<String, String> owners, GameContent content) {
	public enum Kind {
		/** Le monde solo de l'hôte. */
		WORLD,
		/** Un serveur séparé, sans plugins. */
		SERVER,
		/** Un serveur séparé, à plugins. L'ami n'a rien à installer pour eux. */
		PLUGINS
	}

	/** L'hôte n'a rien pu dire : l'ami peut essayer d'entrer. */
	public static final ModSheet UNKNOWN = new ModSheet(Kind.WORLD, "", "", 0, List.of(), "", "", List.of(), Map.of(), GameContent.UNKNOWN);

	public ModSheet {
		otherProtocols = List.copyOf(otherProtocols);
		mods = List.copyOf(mods);
		owners = Map.copyOf(owners);
	}

	/** Faux si la fiche est vide : il n'y a rien à comparer. */
	public boolean known() {
		return !gameVersion.isEmpty();
	}

	/** Le mod de l'hôte qui porte cet identifiant, ou {@code null}. */
	public SheetMod mod(String id) {
		for (SheetMod mod : mods) if (mod.id().equals(id)) return mod;
		return null;
	}

	/** Le mod qui apporte ce nom : un espace de noms, ou une valeur d'énumération. À défaut, le nom lui-même. */
	String owner(String name) {
		return owners.getOrDefault(name, name);
	}

	/** Vrai si un jeu qui a ce numéro de protocole peut entrer. */
	public boolean accepts(int friendProtocol) {
		return friendProtocol == protocol || otherProtocols.contains(friendProtocol);
	}

	/**
	 * Pour l'envoi. Les plus longues listes sont abrégées si elle ne tient pas dans une liaison lente.
	 *
	 * @throws IllegalStateException si elle reste trop longue
	 */
	public byte[] write() {
		return known() ? SheetWriter.write(this) : new byte[0];
	}

	/**
	 * Lit la fiche reçue de l'hôte. Rien n'y est sûr : la lecture s'arrête à la première valeur invalide ou en trop. Un champ inconnu, lui,
	 * vient d'un Portcraft plus récent et ne gêne pas.
	 *
	 * @return {@link #UNKNOWN} pour une fiche vide
	 */
	public static ModSheet read(byte[] card) throws IOException {
		return card.length == 0 ? UNKNOWN : SheetReader.read(card);
	}
}
