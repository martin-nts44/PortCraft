package portcraft.mods;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import portcraft.core.Replace;
import portcraft.server.ModCatalog;
import portcraft.server.ModCatalog.Published;
import portcraft.server.ModJar;
import portcraft.server.Modrinth.Project;
import portcraft.server.Progress;
import portcraft.server.ServerException;
import portcraft.server.ServerException.Reason;

/**
 * Prépare une installation à part, au format de Modrinth, pour un ami qui joue avec un autre chargeur ou à qui il manque trop de mods. Son
 * lanceur la crée sans toucher à celle qu'il a déjà. Le fichier ne contient que des adresses de Modrinth, et Portcraft lui-même.
 */
public final class MrPack {
	/** Le nom de chaque chargeur dans ce format. */
	private static final Map<String, String> LOADERS = Map.of("fabric", "fabric-loader", "quilt", "quilt-loader", "neoforge", "neoforge", "forge", "forge");
	private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	/**
	 * Un mod que l'installation contiendra.
	 *
	 * @param project ce que Modrinth en dit, ou {@code null} s'il n'en dit rien : ce n'est alors pas forcément le mod annoncé par l'hôte
	 */
	public record Included(SheetMod mod, Published file, Project project) {
	}

	/**
	 * Le fichier écrit.
	 *
	 * @param byHand les mods que Modrinth ne connaît pas : le joueur doit les ajouter lui-même à la nouvelle installation
	 */
	public record Written(Path file, List<Included> included, List<SheetMod> byHand) {
	}

	private MrPack() {
	}

	/**
	 * Écrit ce fichier dans ce dossier, sous un nom choisi ici. Demande à Modrinth quels mods il reconnaît : hors du fil du jeu.
	 *
	 * @param host la fiche de l'hôte
	 * @param friend son nom, pour nommer l'installation, ou une chaîne vide
	 * @param portcraft le .jar de Portcraft de ce joueur, qui doit marcher avec le chargeur de l'hôte. {@code null} s'il n'est pas fait pour lui :
	 *        le joueur devra ajouter l'autre lui-même
	 */
	public static Written write(ModSheet host, String friend, Path portcraft, Path folder, Progress progress) throws ServerException {
		progress.at(Progress.Step.LOOKING, "");
		if (!LOADERS.containsKey(host.loader()) || !version(host.gameVersion()) || !version(host.loaderVersion())) {
			throw new ServerException(Reason.NOT_AVAILABLE, "la fiche ne dit pas avec quel chargeur joue l'hôte");
		}
		if (portcraft != null && !ModJar.read(portcraft, host.loader()).has("portcraft")) {
			throw new ServerException(Reason.NOT_AVAILABLE, "ce fichier de Portcraft ne marche pas avec " + host.loader());
		}
		Map<String, Published> known = ModCatalog.byHash(host.mods().stream().map(SheetMod::sha512).toList(), progress);
		List<Published> found = new ArrayList<>();
		List<SheetMod> named = new ArrayList<>();
		List<SheetMod> byHand = new ArrayList<>();
		Set<String> names = new HashSet<>();
		for (SheetMod mod : host.mods()) {
			if (ModPlan.untouchable(mod.id())) continue;
			Published file = known.get(mod.sha512());
			// Plusieurs mods de la fiche peuvent être livrés dans le même fichier.
			if (file != null && found.contains(file)) continue;
			// Le lanceur exige les deux empreintes.
			if (file == null || file.sha1().isEmpty() || !file.loadsOn(host.loader()) || !names.add(file.file().toLowerCase(Locale.ROOT))) {
				byHand.add(mod);
				continue;
			}
			found.add(file);
			named.add(mod);
		}
		Map<String, Project> projects = found.isEmpty() ? Map.of() : ModCatalog.projects(found.stream().map(Published::project).toList());
		List<Included> included = new ArrayList<>();
		for (int i = 0; i < found.size(); i++) included.add(new Included(named.get(i), found.get(i), projects.get(found.get(i).project())));
		progress.check();
		return new Written(write(index(host, friend, found), portcraft, folder, "portcraft-" + host.gameVersion() + "-" + host.loader()), included, byHand);
	}

	private static JsonObject index(ModSheet host, String friend, List<Published> files) {
		JsonObject index = new JsonObject();
		index.addProperty("formatVersion", 1);
		index.addProperty("game", "minecraft");
		index.addProperty("versionId", "1");
		String name = Bounds.clean(friend, Bounds.NAME);
		index.addProperty("name", name.isEmpty() ? "Portcraft" : "Portcraft - " + name);
		JsonArray list = new JsonArray();
		for (Published file : files) {
			JsonObject hashes = new JsonObject();
			hashes.addProperty("sha1", file.sha1());
			hashes.addProperty("sha512", file.sha512());
			JsonObject sides = new JsonObject();
			sides.addProperty("client", "required");
			sides.addProperty("server", "optional");
			JsonArray downloads = new JsonArray();
			downloads.add(file.url());
			JsonObject each = new JsonObject();
			each.addProperty("path", "mods/" + file.file());
			each.add("hashes", hashes);
			each.add("env", sides);
			each.add("downloads", downloads);
			each.addProperty("fileSize", file.size());
			list.add(each);
		}
		index.add("files", list);
		JsonObject needs = new JsonObject();
		needs.addProperty("minecraft", host.gameVersion());
		needs.addProperty(LOADERS.get(host.loader()), host.loaderVersion());
		index.add("dependencies", needs);
		return index;
	}

	private static Path write(JsonObject index, Path portcraft, Path folder, String name) throws ServerException {
		Path partial = null;
		try {
			Files.createDirectories(folder);
			partial = Files.createTempFile(folder, "portcraft-", ".part");
			try (OutputStream out = Files.newOutputStream(partial); ZipOutputStream zip = new ZipOutputStream(out)) {
				zip.putNextEntry(new ZipEntry("modrinth.index.json"));
				zip.write(JSON.toJson(index).getBytes(StandardCharsets.UTF_8));
				if (portcraft != null) {
					// Son nom d'origine peut contenir n'importe quoi, comme « (1) » ou un accent mal lu par un lanceur.
					zip.putNextEntry(new ZipEntry("overrides/mods/portcraft.jar"));
					Files.copy(portcraft, zip);
				}
			}
			for (int i = 1;; i++) {
				Path file = folder.resolve(name + (i == 1 ? "" : "-" + i) + ".mrpack");
				// Un essai d'avant, que le joueur garde peut-être : prendre le numéro suivant.
				if (Files.exists(file)) continue;
				Replace.move(partial, file);
				return file;
			}
		} catch (IOException e) {
			throw ModPlan.failure(folder, e);
		} finally {
			try {
				if (partial != null) Files.deleteIfExists(partial);
			} catch (IOException e) {
				// Un fichier d'attente de trop ne gêne rien.
			}
		}
	}

	/** Écrit dans le fichier et dans son nom : rien d'autre qu'un numéro. */
	private static boolean version(String text) {
		return text.matches("[0-9A-Za-z][0-9A-Za-z.+_-]{0,39}") && !text.contains("..");
	}
}
