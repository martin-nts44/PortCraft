package portcraft.core;

import java.io.Closeable;

/**
 * La liaison entre un ami et l'hôte : une connexion chiffrée par sens.
 *
 * <p>Deux connexions, parce que le relais de Cloudflare fige une connexion saturée dans les deux sens à la fois
 * (mesuré : bloquée après quelques Mo). Chacune ne porte ici que les données d'un seul sens.
 */
record Link(SecureLink sending, SecureLink receiving) implements Closeable {
	@Override
	public void close() {
		sending.close();
		receiving.close();
	}
}
