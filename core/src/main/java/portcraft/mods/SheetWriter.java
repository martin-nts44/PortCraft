package portcraft.mods;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.zip.Deflater;

import com.google.gson.stream.JsonWriter;

/** Écrit une fiche que {@link SheetReader} acceptera : ce qu'il refuserait est laissé de côté. */
final class SheetWriter {
	static final int FORMAT = 1;
	static final int MAX_CONTENT = 2 * 1024 * 1024;
	/** La liaison en accepte 256 Ko : on garde de la marge. */
	private static final int MAX_PACKED = 200 * 1024;

	private final ModSheet sheet;
	/** Par registre, puis par espace de noms. Les plus longs groupes y perdent leur liste s'il le faut. */
	private final Map<String, Map<String, Names>> groups = new TreeMap<>();

	private SheetWriter(ModSheet sheet) {
		this.sheet = sheet;
		sheet.content().registries().forEach((registry, byNamespace) -> {
			if (!Bounds.ID.matcher(registry).matches()) return;
			Map<String, Names> kept = new TreeMap<>();
			byNamespace.forEach((namespace, names) -> {
				if (!Bounds.NAMESPACE.matcher(namespace).matches()) return;
				boolean valid = names.list().stream().allMatch(name -> Bounds.PATH.matcher(name).matches());
				// Le contenu du jeu lui-même est le même chez tout le monde : une empreinte suffit à le vérifier.
				Names said = GameContent.ofGame(namespace) ? names.summary()
						: valid ? names : Names.of(names.list().stream().filter(name -> Bounds.PATH.matcher(name).matches()).toList());
				if (said.count() > 0) kept.put(namespace, said);
			});
			if (!kept.isEmpty()) groups.put(registry, kept);
		});
	}

	static byte[] write(ModSheet sheet) {
		SheetWriter writer = new SheetWriter(sheet);
		if (writer.groups.values().stream().mapToInt(Map::size).sum() > Bounds.GROUPS) throw tooLong();
		while (writer.names() > Bounds.NAMES) if (!writer.shorten()) throw tooLong();
		while (true) {
			byte[] text = writer.text();
			if (text.length <= MAX_CONTENT && packed(text) <= MAX_PACKED) return text;
			if (!writer.shorten()) throw tooLong();
			// D'autres du même coup, s'il en reste : recompresser après chacun serait long.
			for (int i = 0; i < 7 && writer.shorten(); i++);
		}
	}

	private static IllegalStateException tooLong() {
		return new IllegalStateException("fiche trop longue");
	}

	private int names() {
		return groups.values().stream().flatMap(byNamespace -> byNamespace.values().stream()).mapToInt(names -> names.list().size()).sum();
	}

	/** Abrège le groupe le plus long. Faux s'il n'en reste aucun. */
	private boolean shorten() {
		Map<String, Names> where = null;
		String longest = null;
		int most = 0;
		for (Map<String, Names> byNamespace : groups.values()) {
			for (Map.Entry<String, Names> group : byNamespace.entrySet()) {
				if (group.getValue().list().size() <= most) continue;
				most = group.getValue().list().size();
				where = byNamespace;
				longest = group.getKey();
			}
		}
		if (where == null) return false;
		where.put(longest, where.get(longest).summary());
		return true;
	}

	private static int packed(byte[] text) {
		Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
		try {
			deflater.setInput(text);
			deflater.finish();
			byte[] buffer = new byte[8 * 1024];
			int size = 0;
			while (!deflater.finished()) size += deflater.deflate(buffer);
			return size;
		} finally {
			deflater.end();
		}
	}

	private byte[] text() {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (JsonWriter out = new JsonWriter(new OutputStreamWriter(bytes, StandardCharsets.UTF_8))) {
			out.beginObject();
			out.name("format").value(FORMAT);
			out.name("kind").value(sheet.kind().name());
			if (Bounds.PLAYER.matcher(sheet.host()).matches()) out.name("host").value(sheet.host());
			out.name("game").value(sheet.gameVersion());
			out.name("protocol").value(sheet.protocol());
			out.name("otherProtocols").beginArray();
			for (int protocol : sheet.otherProtocols().stream().limit(Bounds.PROTOCOLS).toList()) out.value(protocol);
			out.endArray();
			out.name("loader").value(sheet.loader());
			out.name("loaderVersion").value(Bounds.clean(sheet.loaderVersion(), Bounds.VERSION));
			out.name("complete").value(sheet.content().complete());
			out.name("mods").beginArray();
			Set<String> ids = new HashSet<>();
			for (SheetMod mod : allowed(sheet.mods(), mod -> Bounds.MOD.matcher(mod.id()).matches() && ids.add(mod.id()), Bounds.MODS)) write(out, mod);
			out.endArray();
			out.name("owners").beginObject();
			for (Map.Entry<String, String> owner : allowed(List.copyOf(new TreeMap<>(sheet.owners()).entrySet()),
					owner -> Bounds.OWNED.matcher(owner.getKey()).matches() && Bounds.MOD.matcher(owner.getValue()).matches(), Bounds.GROUPS)) out.name(owner.getKey()).value(owner.getValue());
			out.endObject();
			out.name("content").beginObject();
			for (Map.Entry<String, Map<String, Names>> registry : groups.entrySet()) {
				out.name(registry.getKey()).beginObject();
				for (Map.Entry<String, Names> group : registry.getValue().entrySet()) write(out.name(group.getKey()), group.getValue());
				out.endObject();
			}
			out.endObject();
			write(out.name("optional"), sheet.content().optional(), Bounds.ID, Bounds.MARKS);
			out.name("channels").beginArray();
			for (Channel channel : allowed(sheet.content().channels(), channel -> Bounds.ID.matcher(channel.id()).matches(), Bounds.CHANNELS)) write(out, channel);
			out.endArray();
			int left = Bounds.VALUES;
			out.name("enums").beginArray();
			for (Extension extension : allowed(sheet.content().enums(), extension -> Bounds.CLASS.matcher(extension.type()).matches(), Bounds.ENUMS)) {
				out.beginObject();
				out.name("type").value(extension.type());
				out.name("flow").value(extension.flow());
				write(out.name("values"), extension.values(), Bounds.OWNED, left);
				left = Math.max(0, left - extension.values().size());
				out.endObject();
			}
			out.endArray();
			write(out.name("flags"), new TreeSet<>(sheet.content().flags()), Bounds.ID, Bounds.MARKS);
			write(out.name("dataMaps"), new TreeSet<>(sheet.content().dataMaps()), Bounds.PAIR, Bounds.MARKS);
			if (sheet.content().blocks() != null) write(out.name("blocks"), sheet.content().blocks().summary());
			out.endObject();
		} catch (IOException e) {
			// En mémoire, rien ne peut échouer.
			throw new IllegalStateException(e);
		}
		return bytes.toByteArray();
	}

	private static <T> List<T> allowed(List<T> all, Predicate<T> valid, int most) {
		return all.stream().filter(valid).limit(most).toList();
	}

	private static void write(JsonWriter out, Collection<String> texts, Pattern valid, int most) throws IOException {
		out.beginArray();
		for (String text : texts.stream().filter(text -> valid.matcher(text).matches()).limit(most).toList()) out.value(text);
		out.endArray();
	}

	private static void write(JsonWriter out, Names names) throws IOException {
		if (names.listed()) {
			out.beginArray();
			for (String name : names.list()) out.value(name);
			out.endArray();
			return;
		}
		out.beginObject();
		out.name("count").value(names.count());
		out.name("hash").value(names.hash());
		out.endObject();
	}

	private static void write(JsonWriter out, Channel channel) throws IOException {
		out.beginObject();
		out.name("id").value(channel.id());
		out.name("phase").value(channel.phase());
		out.name("version").value(channel.version());
		if (!channel.flow().isEmpty()) out.name("flow").value(channel.flow());
		if (channel.optional()) out.name("optional").value(true);
		out.endObject();
	}

	private static void write(JsonWriter out, SheetMod mod) throws IOException {
		out.beginObject();
		out.name("id").value(mod.id());
		out.name("name").value(Bounds.clean(mod.name(), Bounds.NAME));
		out.name("version").value(Bounds.clean(mod.version(), Bounds.VERSION));
		if (Bounds.file(mod.file())) out.name("file").value(mod.file());
		if (mod.size() > 0 && mod.size() <= Bounds.MAX_FILE) out.name("size").value(mod.size());
		if (Bounds.SHA512.matcher(mod.sha512()).matches()) out.name("sha512").value(mod.sha512());
		if (!mod.needs().isEmpty()) write(out.name("needs"), mod.needs(), Bounds.MOD, Bounds.NEEDS);
		Origin origin = mod.origin();
		if (origin != null && origin.project() > 0 && origin.file() > 0) {
			out.name("curseforge").beginObject();
			out.name("project").value(origin.project());
			out.name("file").value(origin.file());
			if (Bounds.SLUG.matcher(origin.slug()).matches()) out.name("slug").value(origin.slug());
			out.endObject();
		}
		if (mod.advised()) out.name("advised").value(true);
		out.endObject();
	}
}
