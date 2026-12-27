package portcraft.mods;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

/**
 * Tient un mod ouvert comme le fait le chargeur Fabric, jusqu'à ce qu'on lui écrive une ligne : « ferme » ou « plante ». Avec un second
 * argument, dit aussi que ce jeu a Portcraft.
 */
public final class FakeGame {
	private FakeGame() {
	}

	public static void main(String[] args) throws Exception {
		URLClassLoader mods = new URLClassLoader(new URL[] { Path.of(args[0]).toUri().toURL() }, null);
		mods.getResource("fabric.mod.json");
		if (args.length > 1) {
			ModJournal.gameStarted(Path.of(args[1]));
			// Le verrou se prend sur un autre fil.
			Thread.sleep(200);
		}
		System.out.println("ouvert");
		if (System.console() == null && new String(System.in.readNBytes(1)).equals("p")) Runtime.getRuntime().halt(-1);
		System.exit(0);
	}
}
