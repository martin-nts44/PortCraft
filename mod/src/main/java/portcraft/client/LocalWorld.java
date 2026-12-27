package portcraft.client;

/** Ajouté au serveur intégré de Minecraft par {@code IntegratedServerMixin}. */
public interface LocalWorld {
	/** Ouvre le monde sur ce PC seulement : ni le réseau local ni Internet n'y accèdent directement. */
	boolean portcraft$open(int port);

	/** Rend le monde à nouveau solo : le menu pause remet le jeu en pause. */
	void portcraft$close();
}
