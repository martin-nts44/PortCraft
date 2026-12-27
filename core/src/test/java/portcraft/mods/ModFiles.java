package portcraft.mods;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import portcraft.server.ModCatalog;

/** De faux mods, et l'état d'un dossier, pour les essais. */
public final class ModFiles {
	private ModFiles() {
	}

	/** @param more la suite de la fiche, comme {@code "depends":{"lib":"*"}} */
	public static byte[] fabric(String id, String version, String... more) {
		return jar("fabric.mod.json", sheet(id, version, more).getBytes(StandardCharsets.UTF_8));
	}

	public static String sheet(String id, String version, String... more) {
		return "{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"" + version + "\",\"name\":\"Mod " + id + "\"" + (more.length == 0 ? "" : ",")
				+ String.join(",", more) + "}";
	}

	/** @param needs un identifiant, un type, une condition de version, puis le mod suivant */
	public static byte[] neoforge(String id, String version, String... needs) {
		return jar("META-INF/neoforge.mods.toml", toml(id, version, needs).getBytes(StandardCharsets.UTF_8));
	}

	public static String toml(String id, String version, String... needs) {
		StringBuilder text = new StringBuilder("modLoader=\"javafml\"\nloaderVersion=\"[4,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"" + version
				+ "\"\ndisplayName=\"Mod " + id + "\"\n");
		for (int i = 0; i < needs.length; i += 3) {
			text.append("[[dependencies." + id + "]]\nmodId=\"" + needs[i] + "\"\ntype=\"" + needs[i + 1] + "\" # commentaire\nversionRange=\"" + needs[i + 2]
					+ "\"\nordering=\"NONE\"\nside=\"BOTH\"\n");
		}
		return text.toString();
	}

	/** @param entries un nom puis son contenu, texte ou octets, un autre nom... */
	public static byte[] jar(Object... entries) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (int i = 0; i < entries.length; i += 2) {
				ZipEntry entry = new ZipEntry((String) entries[i]);
				// Une date fixe : deux copies du même mod ont la même empreinte, même faites à quelques secondes d'écart.
				entry.setTimeLocal(LocalDateTime.of(2000, 1, 1, 0, 0));
				zip.putNextEntry(entry);
				zip.write(entries[i + 1] instanceof String text ? text.getBytes(StandardCharsets.UTF_8) : (byte[]) entries[i + 1]);
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		return bytes.toByteArray();
	}

	public static Path put(Path folder, String name, byte[] content) {
		try {
			Files.createDirectories(folder);
			return Files.write(folder.resolve(name), content);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	/** Chaque fichier de ces dossiers, avec le début de son empreinte. */
	public static Map<String, String> state(Path... folders) throws IOException {
		Map<String, String> state = new TreeMap<>();
		for (Path folder : folders) {
			if (!Files.isDirectory(folder)) continue;
			try (Stream<Path> files = Files.list(folder)) {
				for (Path file : files.filter(Files::isRegularFile).toList()) {
					state.put(folder.getFileName() + "/" + file.getFileName(), ModCatalog.hash(file).substring(0, 12));
				}
			}
		}
		return state;
	}
}
