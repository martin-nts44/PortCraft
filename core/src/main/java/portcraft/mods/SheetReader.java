package portcraft.mods;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import portcraft.core.PortcraftException;

/** Lit une fiche au fil de l'eau : une fiche piégée est refusée avant d'avoir rempli la mémoire. */
final class SheetReader {
	/** Bien plus qu'il n'en faut : un champ inconnu ne doit pas pouvoir s'enfoncer sans fin. */
	private static final int MAX_DEPTH = 16;

	private final JsonReader in;
	private int groups;
	private int names;
	private int values;

	private int format;
	private ModSheet.Kind kind = ModSheet.Kind.WORLD;
	private String host = "";
	private String game = "";
	private int protocol;
	private final Set<Integer> otherProtocols = new TreeSet<>();
	private String loader = "";
	private String loaderVersion = "";
	private boolean complete;
	private final Map<String, SheetMod> mods = new LinkedHashMap<>();
	private final Map<String, String> owners = new HashMap<>();
	private final Map<String, Map<String, Names>> content = new HashMap<>();
	private final Set<String> optional = new HashSet<>();
	private final List<Channel> channels = new ArrayList<>();
	private final List<Extension> enums = new ArrayList<>();
	private final Set<String> flags = new HashSet<>();
	private final Set<String> dataMaps = new HashSet<>();
	private Names blocks;

	private interface Field {
		/** @return faux si ce champ n'est pas connu */
		boolean read(String name) throws IOException;
	}

	private interface Item {
		void read() throws IOException;
	}

	private SheetReader(byte[] card) {
		in = new JsonReader(new InputStreamReader(new ByteArrayInputStream(card), StandardCharsets.UTF_8));
	}

	static ModSheet read(byte[] card) throws IOException {
		try {
			if (card.length > SheetWriter.MAX_CONTENT) throw new IOException("trop longue");
			return new SheetReader(card).sheet();
		} catch (IOException | RuntimeException e) {
			// Sans rien en recopier : tout y vient de l'hôte.
			throw new PortcraftException(PortcraftException.Reason.OTHER_MOD_VERSION, "fiche illisible");
		}
	}

	private ModSheet sheet() throws IOException {
		object(this::field);
		require(in.peek() == JsonToken.END_DOCUMENT && format == SheetWriter.FORMAT && !game.isEmpty() && protocol > 0);
		return new ModSheet(kind, host, game, protocol, List.copyOf(otherProtocols), loader, loaderVersion, List.copyOf(mods.values()), owners,
				new GameContent(content, optional, channels, enums, flags, dataMaps, blocks, complete));
	}

	private boolean field(String field) throws IOException {
		switch (field) {
			case "format" -> format = in.nextInt();
			case "kind" -> kind = kind(text(40));
			case "host" -> {
				// Il ne sert qu'à écrire « jouer avec Alex » : sans lui, la fiche reste bonne.
				String name = in.nextString();
				host = Bounds.PLAYER.matcher(name).matches() ? name : "";
			}
			case "game" -> game = match(Bounds.GAME);
			case "protocol" -> protocol = positive();
			case "otherProtocols" -> array(() -> add(otherProtocols, positive(), Bounds.PROTOCOLS));
			case "loader" -> loader = match(Bounds.LOADER);
			case "loaderVersion" -> loaderVersion = Bounds.clean(text(1000), Bounds.VERSION);
			case "complete" -> complete = in.nextBoolean();
			case "mods" -> array(this::mod);
			case "owners" -> object(owned -> {
				require(owners.size() < Bounds.GROUPS && Bounds.OWNED.matcher(owned).matches());
				owners.put(owned, match(Bounds.MOD));
				return true;
			});
			case "content" -> object(this::registry);
			case "optional" -> marks(optional, Bounds.ID);
			case "channels" -> array(this::channel);
			case "enums" -> array(this::extension);
			case "flags" -> marks(flags, Bounds.ID);
			case "dataMaps" -> marks(dataMaps, Bounds.PAIR);
			case "blocks" -> blocks = summary();
			default -> {
				return false;
			}
		}
		return true;
	}

	/** Une sorte d'hôte inventée depuis ne change rien à la comparaison. */
	private static ModSheet.Kind kind(String name) {
		for (ModSheet.Kind kind : ModSheet.Kind.values()) if (kind.name().equals(name)) return kind;
		return ModSheet.Kind.SERVER;
	}

	private void mod() throws IOException {
		require(mods.size() < Bounds.MODS);
		var mod = new Object() {
			String id = "";
			String name = "";
			String version = "";
			String file = "";
			long size;
			String sha512 = "";
			final Set<String> needs = new TreeSet<>();
			Origin origin;
			boolean advised;
		};
		object(name -> {
			switch (name) {
				case "id" -> mod.id = match(Bounds.MOD);
				case "name" -> mod.name = Bounds.clean(text(1000), Bounds.NAME);
				case "version" -> mod.version = Bounds.clean(text(1000), Bounds.VERSION);
				case "file" -> {
					mod.file = text(150);
					require(Bounds.file(mod.file));
				}
				case "size" -> {
					mod.size = in.nextLong();
					require(mod.size > 0 && mod.size <= Bounds.MAX_FILE);
				}
				case "sha512" -> mod.sha512 = match(Bounds.SHA512);
				case "needs" -> array(() -> add(mod.needs, match(Bounds.MOD), Bounds.NEEDS));
				case "curseforge" -> mod.origin = origin();
				case "advised" -> mod.advised = in.nextBoolean();
				default -> {
					return false;
				}
			}
			return true;
		});
		require(!mod.id.isEmpty() && !mods.containsKey(mod.id));
		mods.put(mod.id, new SheetMod(mod.id, mod.name.isEmpty() ? mod.id : mod.name, mod.version, mod.file, mod.size, mod.sha512, List.copyOf(mod.needs),
				mod.origin, mod.advised));
	}

	private Origin origin() throws IOException {
		var origin = new Object() {
			int project;
			int file;
			String slug = "";
		};
		object(name -> {
			switch (name) {
				case "project" -> origin.project = positive();
				case "file" -> origin.file = positive();
				case "slug" -> origin.slug = match(Bounds.SLUG);
				default -> {
					return false;
				}
			}
			return true;
		});
		require(origin.project > 0 && origin.file > 0);
		return new Origin(origin.project, origin.file, origin.slug);
	}

	private boolean registry(String registry) throws IOException {
		require(Bounds.ID.matcher(registry).matches() && content.size() < Bounds.GROUPS);
		Map<String, Names> byNamespace = content.computeIfAbsent(registry, key -> new HashMap<>());
		object(namespace -> {
			require(Bounds.NAMESPACE.matcher(namespace).matches() && ++groups <= Bounds.GROUPS);
			byNamespace.put(namespace, names());
			return true;
		});
		return true;
	}

	private Names names() throws IOException {
		if (in.peek() == JsonToken.BEGIN_OBJECT) return summary();
		List<String> list = new ArrayList<>();
		array(() -> {
			require(++names <= Bounds.NAMES);
			list.add(match(Bounds.PATH));
		});
		return Names.of(list);
	}

	private Names summary() throws IOException {
		var summary = new Object() {
			int count;
			String hash = "";
		};
		object(name -> {
			switch (name) {
				case "count" -> summary.count = positive();
				case "hash" -> summary.hash = match(Bounds.HASH);
				default -> {
					return false;
				}
			}
			return true;
		});
		require(summary.count > 0);
		return new Names(Set.of(), summary.count, summary.hash);
	}

	private void channel() throws IOException {
		require(channels.size() < Bounds.CHANNELS);
		var channel = new Object() {
			String id = "";
			String phase = "";
			String version = "";
			String flow = "";
			boolean optional;
		};
		object(name -> {
			switch (name) {
				case "id" -> channel.id = match(Bounds.ID);
				case "phase" -> channel.phase = match(Bounds.PHASE);
				case "version" -> channel.version = text(1000);
				case "flow" -> channel.flow = match(Bounds.FLOW);
				case "optional" -> channel.optional = in.nextBoolean();
				default -> {
					return false;
				}
			}
			return true;
		});
		require(!channel.id.isEmpty() && !channel.phase.isEmpty());
		channels.add(new Channel(channel.id, channel.phase, channel.version, channel.flow, channel.optional));
	}

	private void extension() throws IOException {
		require(enums.size() < Bounds.ENUMS);
		List<String> added = new ArrayList<>();
		var extension = new Object() {
			String type = "";
			String flow = "";
		};
		object(name -> {
			switch (name) {
				case "type" -> extension.type = match(Bounds.CLASS);
				case "flow" -> extension.flow = match(Bounds.FLOW);
				case "values" -> array(() -> {
					require(++values <= Bounds.VALUES);
					added.add(match(Bounds.OWNED));
				});
				default -> {
					return false;
				}
			}
			return true;
		});
		require(!extension.type.isEmpty());
		enums.add(new Extension(extension.type, extension.flow, added));
	}

	private void marks(Set<String> into, Pattern valid) throws IOException {
		array(() -> add(into, match(valid), Bounds.MARKS));
	}

	private static <T> void add(Set<T> into, T value, int most) throws IOException {
		into.add(value);
		require(into.size() <= most);
	}

	private void object(Field field) throws IOException {
		in.beginObject();
		while (in.hasNext()) if (!field.read(in.nextName())) skip();
		in.endObject();
	}

	private void array(Item item) throws IOException {
		in.beginArray();
		while (in.hasNext()) item.read();
		in.endArray();
	}

	private void skip() throws IOException {
		int depth = 0;
		do {
			switch (in.peek()) {
				case BEGIN_OBJECT -> {
					in.beginObject();
					depth++;
				}
				case BEGIN_ARRAY -> {
					in.beginArray();
					depth++;
				}
				case END_OBJECT -> {
					in.endObject();
					depth--;
				}
				case END_ARRAY -> {
					in.endArray();
					depth--;
				}
				case NAME -> in.nextName();
				default -> in.skipValue();
			}
			require(depth <= MAX_DEPTH);
		} while (depth > 0);
	}

	private int positive() throws IOException {
		int number = in.nextInt();
		require(number > 0);
		return number;
	}

	private String match(Pattern valid) throws IOException {
		String text = in.nextString();
		require(valid.matcher(text).matches());
		return text;
	}

	private String text(int most) throws IOException {
		String text = in.nextString();
		require(text.length() <= most);
		return text;
	}

	private static void require(boolean valid) throws IOException {
		if (!valid) throw new IOException("valeur refusée");
	}
}
