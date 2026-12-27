package portcraft.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Le contrat de Minecraft (CLUF). Seul le joueur peut l'accepter : rien ici n'est appelé sans son clic. */
public final class Eula {
	public static final String LINK = "https://aka.ms/MinecraftEULA";

	private static final String FILE = "eula.txt";

	private Eula() {
	}

	public static boolean accepted(Path directory) {
		Path file = directory.resolve(FILE);
		if (!Files.isRegularFile(file)) return false;
		Properties content = new Properties();
		try (var in = Files.newBufferedReader(file, StandardCharsets.ISO_8859_1)) {
			content.load(in);
		} catch (IOException | IllegalArgumentException e) {
			return false;
		}
		return "true".equalsIgnoreCase(content.getProperty("eula", "").strip());
	}

	/** À appeler uniquement quand le joueur vient de cliquer sur « J'accepte », le lien du contrat sous les yeux. */
	public static void accept(Path directory) throws IOException {
		Files.writeString(directory.resolve(FILE), "# " + LINK + "\n# Accepte par le joueur dans Portcraft.\neula=true\n", StandardCharsets.ISO_8859_1);
	}
}
