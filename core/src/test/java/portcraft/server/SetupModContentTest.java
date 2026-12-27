package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SetupModContentTest {
	@TempDir
	Path mods;

	/** @param entries un nom, puis son contenu : texte ou octets */
	private static byte[] zip(Object... entries) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (int i = 0; i < entries.length; i += 2) {
				zip.putNextEntry(new ZipEntry((String) entries[i]));
				zip.write(entries[i + 1] instanceof byte[] content ? content : entries[i + 1].toString().getBytes());
			}
		}
		return bytes.toByteArray();
	}

	private static String mod(String id) {
		return "{\"id\": \"" + id + "\"}";
	}

	@Test
	void findsWhoBringsEachContent() throws IOException {
		Path create = Files.write(mods.resolve("create.jar"), zip("fabric.mod.json", mod("create"), "assets/create/lang/fr_fr.json", "{}"));
		// Il traduit aussi un peu de Create : il ne le remplace pas pour autant.
		Path addon = Files.write(mods.resolve("addon.jar"), zip("fabric.mod.json", mod("addon"), "assets/create/lang/fr_fr.json", "{}",
				"assets/autrenom/blockstates/a.json", "{}"));
		byte[] deep = zip("fabric.mod.json", mod("profond"), "assets/profond/blockstates/a.json", "{}");
		Path outer = Files.write(mods.resolve("boite.jar"), zip("fabric.mod.json", mod("boite"), "META-INF/jars/milieu.jar",
				zip("fabric.mod.json", mod("milieu"), "META-INF/jars/profond.jar", deep)));
		Path broken = Files.writeString(mods.resolve("abime.jar"), "PK pas un zip");
		List<String> content = List.of("autrenom", "create", "nulle-part", "profond");

		Map<String, Set<Path>> owners = ModContent.owners(List.of(create, addon, outer, broken), content, new Progress());
		assertEquals(Map.of("create", Set.of(create), "autrenom", Set.of(addon), "profond", Set.of(outer)), owners);
		assertEquals(List.of("create", "nulle-part"), ModContent.missing(content, owners, List.of(addon, outer)));
		assertEquals(List.of("nulle-part"), ModContent.missing(content, owners, List.of(create, addon, outer)));
		// Tri en échec ou dossier vide : tout manque.
		assertEquals(content, ModContent.missing(content, Map.of(), List.of()));
	}

	@Test
	void namesTheModsThatAWorldWouldMissInThisGame() throws IOException {
		Files.write(mods.resolve("create.jar"), zip("fabric.mod.json", mod("create"), "assets/create/blockstates/a.json", "{}"));
		Files.write(mods.resolve("epees.jar"), zip("fabric.mod.json", mod("epees"), "assets/epees/models/item/a.json", "{}"));
		// Rien de lui ne reste dans un monde.
		Files.write(mods.resolve("rapide.jar"), zip("fabric.mod.json", mod("rapide"), "assets/rapide/lang/fr_fr.json", "{}"));
		Files.write(mods.resolve("coupe.jar.disabled"), zip("fabric.mod.json", mod("coupe"), "assets/coupe/blockstates/a.json", "{}"));
		assertEquals(List.of("create", "epees"), ModContent.absent(mods, id -> false, new Progress()));
		// Ses blocs sont dans un mod qu'il contient.
		byte[] deep = zip("fabric.mod.json", mod("blocs"), "assets/blocs/blockstates/a.json", "{}");
		Files.write(mods.resolve("paquet.jar"), zip("fabric.mod.json", mod("paquet"), "META-INF/jars/milieu.jar",
				zip("fabric.mod.json", mod("milieu"), "META-INF/jars/blocs.jar", deep)));
		assertEquals(List.of("create", "epees", "paquet"), ModContent.absent(mods, id -> false, new Progress()));
		assertEquals(List.of("paquet"), ModContent.absent(mods, List.of("create", "epees")::contains, new Progress()));
		Files.delete(mods.resolve("paquet.jar"));
		assertEquals(List.of("epees"), ModContent.absent(mods, "create"::equals, new Progress()));
		assertEquals(List.of(), ModContent.absent(mods.resolve("absent"), id -> false, new Progress()));
	}

	@Test
	void stopsWhenAsked() throws IOException {
		Path mod = Files.write(mods.resolve("a.jar"), zip("fabric.mod.json", mod("a")));
		Progress progress = new Progress();
		progress.cancel();
		assertThrows(ServerException.class, () -> ModContent.owners(List.of(mod), List.of("a"), progress));
		assertEquals(Map.of(), ModContent.owners(List.of(mod), List.of(), progress));
	}
}
