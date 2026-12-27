package portcraft.server;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Un fichier de données de Minecraft, comme level.dat. Ce qui n'est pas modifié se réécrit à l'identique, dans le même ordre.
 *
 * <p>Les valeurs sont des objets Java ordinaires : {@code Byte}, {@code Short}, {@code Integer}, {@code Long}, {@code Float},
 * {@code Double}, {@code byte[]}, {@code String}, {@link Listing}, {@code Map}, {@code int[]} et {@code long[]}.
 */
final class Nbt {
	/** Un level.dat fait quelques Ko, et quelques Mo avec beaucoup de mods. */
	static final int MAX_SIZE = 64 * 1024 * 1024;
	/** La limite de Minecraft. */
	static final int MAX_DEPTH = 512;
	/** Une valeur d'un octet dans le fichier peut en prendre cinquante en mémoire. */
	static final int MAX_TAGS = 2_000_000;

	private static final byte LIST = 9;
	private static final byte COMPOUND = 10;
	/** La plus petite place que prend une valeur de chaque type, pour refuser une liste plus longue que le fichier. */
	private static final int[] LEAST = {0, 1, 2, 4, 8, 4, 8, 4, 2, 5, 1, 4, 4};

	private final String name;
	private final boolean compressed;
	private final Map<String, Object> root;

	/** Une liste, dont tous les éléments ont le même type. Il est gardé même si elle est vide. */
	record Listing(byte type, List<Object> values) {
	}

	private Nbt(String name, boolean compressed, Map<String, Object> root) {
		this.name = name;
		this.compressed = compressed;
		this.root = root;
	}

	/** Un nouveau fichier, compressé comme Minecraft le fait. */
	static Nbt of(Map<String, Object> root) {
		return new Nbt("", true, root);
	}

	static Nbt read(Path file) throws IOException {
		try (InputStream in = Files.newInputStream(file)) {
			return parse(bounded(in));
		}
	}

	static Nbt parse(byte[] content) throws IOException {
		boolean compressed = content.length > 2 && content[0] == (byte) 0x1f && content[1] == (byte) 0x8b;
		if (compressed) {
			try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(content))) {
				content = bounded(in);
			}
		}
		Reader reader = new Reader(content);
		if (reader.in.readByte() != COMPOUND) throw new IOException("ce ne sont pas des données de Minecraft");
		String name = reader.in.readUTF();
		return new Nbt(name, compressed, reader.compound(1));
	}

	private static byte[] bounded(InputStream in) throws IOException {
		byte[] content = in.readNBytes(MAX_SIZE + 1);
		if (content.length > MAX_SIZE) throw new IOException("fichier de données trop grand");
		return content;
	}

	Map<String, Object> root() {
		return root;
	}

	byte[] bytes() throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(compressed ? new GZIPOutputStream(bytes) : (OutputStream) bytes)) {
			out.writeByte(COMPOUND);
			out.writeUTF(name);
			write(out, root);
		}
		return bytes.toByteArray();
	}

	// ---- Lire une valeur, sans jamais échouer sur un type inattendu ----

	/** {@code null} si cette clé manque ou n'est pas un groupe. */
	@SuppressWarnings("unchecked")
	static Map<String, Object> map(Map<String, Object> parent, String key) {
		return parent != null && parent.get(key) instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
	}

	static long number(Map<String, Object> parent, String key, long otherwise) {
		return parent != null && parent.get(key) instanceof Number number ? number.longValue() : otherwise;
	}

	/** {@code null} si cette clé manque ou n'est pas un texte. */
	static String text(Map<String, Object> parent, String key) {
		return parent != null && parent.get(key) instanceof String text ? text : null;
	}

	/** L'identifiant d'un joueur, écrit en quatre nombres, ou en deux avant la 1.16. {@code null} s'il manque. */
	static UUID uuid(Map<String, Object> player) {
		UUID id = uuid(player.get("UUID"));
		if (id != null) return id;
		return player.get("UUIDMost") instanceof Long most && player.get("UUIDLeast") instanceof Long least ? new UUID(most, least) : null;
	}

	/** {@code null} si cette valeur n'est pas un identifiant écrit en quatre nombres. */
	static UUID uuid(Object value) {
		if (!(value instanceof int[] parts) || parts.length != 4) return null;
		return new UUID((long) parts[0] << 32 | parts[1] & 0xffffffffL, (long) parts[2] << 32 | parts[3] & 0xffffffffL);
	}

	// ---- Format ----

	private static final class Reader {
		private final ByteArrayInputStream bytes;
		private final DataInputStream in;
		private int left = MAX_TAGS;

		Reader(byte[] content) {
			bytes = new ByteArrayInputStream(content);
			in = new DataInputStream(bytes);
		}

		private Map<String, Object> compound(int depth) throws IOException {
			deeper(depth);
			Map<String, Object> values = new LinkedHashMap<>();
			for (byte type = in.readByte(); type != 0; type = in.readByte()) {
				String key = in.readUTF();
				values.put(key, value(type, depth));
			}
			return values;
		}

		private Listing list(int depth) throws IOException {
			deeper(depth);
			byte type = in.readByte();
			int count = in.readInt();
			if (count == 0) return new Listing(type, new ArrayList<>());
			if (type <= 0 || type >= LEAST.length) throw new IOException("liste de type inconnu");
			check(count, LEAST[type]);
			List<Object> values = new ArrayList<>(Math.min(count, 1024));
			for (int i = 0; i < count; i++) values.add(value(type, depth));
			return new Listing(type, values);
		}

		private Object value(byte type, int depth) throws IOException {
			if (--left < 0) throw new IOException("trop de données");
			return switch (type) {
				case 1 -> in.readByte();
				case 2 -> in.readShort();
				case 3 -> in.readInt();
				case 4 -> in.readLong();
				case 5 -> in.readFloat();
				case 6 -> in.readDouble();
				case 7 -> in.readNBytes(length(1));
				case 8 -> in.readUTF();
				case LIST -> list(depth + 1);
				case COMPOUND -> compound(depth + 1);
				case 11 -> {
					int[] values = new int[length(4)];
					for (int i = 0; i < values.length; i++) values[i] = in.readInt();
					yield values;
				}
				case 12 -> {
					long[] values = new long[length(8)];
					for (int i = 0; i < values.length; i++) values[i] = in.readLong();
					yield values;
				}
				default -> throw new IOException("donnée de type inconnu");
			};
		}

		private int length(int size) throws IOException {
			int length = in.readInt();
			check(length, size);
			return length;
		}

		/** Une longueur annoncée ne vaut que si le fichier contient vraiment autant de données. */
		private void check(int count, int size) throws IOException {
			if (count < 0 || (long) count * size > bytes.available()) throw new EOFException("données incomplètes");
		}

		private static void deeper(int depth) throws IOException {
			if (depth > MAX_DEPTH) throw new IOException("données trop imbriquées");
		}
	}

	private static void write(DataOutputStream out, Object value) throws IOException {
		switch (value) {
			case Byte number -> out.writeByte(number);
			case Short number -> out.writeShort(number);
			case Integer number -> out.writeInt(number);
			case Long number -> out.writeLong(number);
			// Les bits tels quels : Java réécrirait sinon à sa façon les valeurs qui ne sont pas des nombres.
			case Float number -> out.writeInt(Float.floatToRawIntBits(number));
			case Double number -> out.writeLong(Double.doubleToRawLongBits(number));
			case byte[] values -> {
				out.writeInt(values.length);
				out.write(values);
			}
			case String text -> out.writeUTF(text);
			case Listing list -> {
				out.writeByte(list.type);
				out.writeInt(list.values.size());
				for (Object one : list.values) write(out, one);
			}
			case Map<?, ?> map -> {
				for (Map.Entry<?, ?> entry : map.entrySet()) {
					out.writeByte(type(entry.getValue()));
					out.writeUTF((String) entry.getKey());
					write(out, entry.getValue());
				}
				out.writeByte(0);
			}
			case int[] values -> {
				out.writeInt(values.length);
				for (int one : values) out.writeInt(one);
			}
			case long[] values -> {
				out.writeInt(values.length);
				for (long one : values) out.writeLong(one);
			}
			default -> throw new IllegalArgumentException(value.getClass().getName());
		}
	}

	private static int type(Object value) {
		return switch (value) {
			case Byte number -> 1;
			case Short number -> 2;
			case Integer number -> 3;
			case Long number -> 4;
			case Float number -> 5;
			case Double number -> 6;
			case byte[] values -> 7;
			case String text -> 8;
			case Listing list -> LIST;
			case Map<?, ?> map -> COMPOUND;
			case int[] values -> 11;
			case long[] values -> 12;
			default -> throw new IllegalArgumentException(value.getClass().getName());
		};
	}
}
