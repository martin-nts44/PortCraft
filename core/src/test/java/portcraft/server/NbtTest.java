package portcraft.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.Test;

class NbtTest {
	private interface Content {
		void write(DataOutputStream out) throws IOException;
	}

	private static byte[] bytes(Content content) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		content.write(new DataOutputStream(bytes));
		return bytes.toByteArray();
	}

	/** Un fichier non compressé dont le groupe principal contient une valeur « a » de ce type. */
	private static byte[] holding(int type, Content value) throws IOException {
		return bytes(out -> {
			out.writeByte(10);
			out.writeUTF("");
			out.writeByte(type);
			out.writeUTF("a");
			value.write(out);
			out.writeByte(0);
		});
	}

	/** Tous les types, écrits à la main comme le fait Minecraft. */
	private static byte[] everything() throws IOException {
		return bytes(out -> {
			out.writeByte(10);
			out.writeUTF("racine");
			out.writeByte(1);
			out.writeUTF("octet");
			out.writeByte(-3);
			out.writeByte(2);
			out.writeUTF("court");
			out.writeShort(-300);
			out.writeByte(3);
			out.writeUTF("entier");
			out.writeInt(Integer.MIN_VALUE);
			out.writeByte(4);
			out.writeUTF("long");
			out.writeLong(Long.MIN_VALUE + 1);
			out.writeByte(5);
			out.writeUTF("flottant");
			// Ni un nombre, ni la façon habituelle de l'écrire.
			out.writeInt(0x7fc12345);
			out.writeByte(6);
			out.writeUTF("double");
			out.writeLong(0xfff8000000abcdefL);
			out.writeByte(7);
			out.writeUTF("octets");
			out.writeInt(3);
			out.write(new byte[] {1, 0, -1});
			out.writeByte(8);
			out.writeUTF("texte");
			out.writeUTF("été \0 \ud83d\ude00 §");
			out.writeByte(9);
			out.writeUTF("liste");
			out.writeByte(9);
			out.writeInt(2);
			out.writeByte(8);
			out.writeInt(1);
			out.writeUTF("x");
			out.writeByte(0);
			out.writeInt(0);
			out.writeByte(9);
			out.writeUTF("liste vide typée");
			out.writeByte(10);
			out.writeInt(0);
			out.writeByte(10);
			out.writeUTF("groupe");
			out.writeByte(10);
			out.writeUTF("");
			out.writeByte(0);
			out.writeByte(0);
			out.writeByte(11);
			out.writeUTF("entiers");
			out.writeInt(2);
			out.writeInt(7);
			out.writeInt(-7);
			out.writeByte(12);
			out.writeUTF("longs");
			out.writeInt(1);
			out.writeLong(1L << 40);
			out.writeByte(0);
		});
	}

	private static byte[] zip(byte[] content) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
			out.write(content);
		}
		return bytes.toByteArray();
	}

	@Test
	void rewritesEveryTypeIdentically() throws IOException {
		byte[] content = everything();
		assertArrayEquals(content, Nbt.parse(content).bytes());
		assertArrayEquals(zip(content), Nbt.parse(zip(content)).bytes());
	}

	@Test
	void changesOnlyWhatIsAsked() throws IOException {
		Nbt file = Nbt.parse(everything());
		file.root().put("entier", 5);
		file.root().remove("longs");
		Nbt again = Nbt.parse(file.bytes());
		assertEquals(5L, Nbt.number(again.root(), "entier", 0));
		assertNull(again.root().get("longs"));
		assertEquals(-300L, Nbt.number(again.root(), "court", 0));
		assertEquals("été \0 \ud83d\ude00 §", Nbt.text(again.root(), "texte"));
		assertEquals(List.of("octet", "court", "entier"), again.root().keySet().stream().limit(3).toList());
	}

	@Test
	void readsValuesWithoutTrustingTheirType() throws IOException {
		Map<String, Object> root = Nbt.parse(everything()).root();
		assertNull(Nbt.map(root, "texte"));
		assertNull(Nbt.map(null, "texte"));
		assertNull(Nbt.text(root, "entier"));
		assertEquals(-1, Nbt.number(root, "texte", -1));
		assertEquals(-1, Nbt.number(root, "absent", -1));
	}

	@Test
	void readsBothFormsOfPlayerId() {
		UUID id = UUID.fromString("aed59fb0-518b-34d8-99d7-1328d1880c72");
		int[] parts = {(int) (id.getMostSignificantBits() >> 32), (int) id.getMostSignificantBits(), (int) (id.getLeastSignificantBits() >> 32),
				(int) id.getLeastSignificantBits()};
		assertEquals(id, Nbt.uuid(Map.of("UUID", parts)));
		assertEquals(id, Nbt.uuid(Map.of("UUIDMost", id.getMostSignificantBits(), "UUIDLeast", id.getLeastSignificantBits())));
		assertNull(Nbt.uuid(Map.of("UUID", new int[3])));
		assertNull(Nbt.uuid(Map.of()));
	}

	@Test
	void refusesATruncatedFileWhereverItStops() throws IOException {
		byte[] content = everything();
		for (int length = 0; length < content.length; length++) {
			byte[] cut = Arrays.copyOf(content, length);
			assertThrows(IOException.class, () -> Nbt.parse(cut), "coupé à " + length);
		}
		byte[] zipped = zip(content);
		for (int length = 0; length < zipped.length; length += 7) {
			byte[] cut = Arrays.copyOf(zipped, length);
			assertThrows(IOException.class, () -> Nbt.parse(cut), "archive coupée à " + length);
		}
	}

	@Test
	void refusesLengthsTheFileCannotHold() throws IOException {
		for (int length : new int[] {-1, Integer.MIN_VALUE, 1, Integer.MAX_VALUE}) {
			for (int type : new int[] {7, 11, 12}) {
				byte[] array = holding(type, out -> out.writeInt(length));
				assertThrows(IOException.class, () -> Nbt.parse(array), "tableau " + type + " de " + length);
			}
			for (int type = 0; type <= 13; type++) {
				int inside = type;
				byte[] list = holding(9, out -> {
					out.writeByte(inside);
					out.writeInt(length);
				});
				if (length == 1 && type == 10) assertThrows(IOException.class, () -> Nbt.parse(Arrays.copyOf(list, list.length - 1)));
				else if (length != 1 || type != 1) assertThrows(IOException.class, () -> Nbt.parse(list), "liste " + type + " de " + length);
			}
		}
	}

	@Test
	void refusesUnknownTypesAndOtherFiles() throws IOException {
		for (int type : new int[] {13, 127, -1}) {
			byte[] content = holding(type, out -> out.writeInt(0));
			assertThrows(IOException.class, () -> Nbt.parse(content));
		}
		assertThrows(IOException.class, () -> Nbt.parse("{\"json\": true}".getBytes()));
	}

	@Test
	void refusesBottomlessData() throws IOException {
		for (int depth : new int[] {Nbt.MAX_DEPTH - 1, 100_000}) {
			byte[] lists = holding(9, out -> {
				for (int i = 1; i < depth; i++) {
					out.writeByte(9);
					out.writeInt(1);
				}
				out.writeByte(0);
				out.writeInt(0);
			});
			if (depth < Nbt.MAX_DEPTH) assertArrayEquals(lists, Nbt.parse(lists).bytes());
			else assertThrows(IOException.class, () -> Nbt.parse(lists));
		}
	}

	@Test
	void refusesTinyFilesThatWouldFillTheMemory() throws IOException {
		byte[] many = holding(9, out -> {
			out.writeByte(10);
			out.writeInt(Nbt.MAX_TAGS + 1);
			out.write(new byte[Nbt.MAX_TAGS + 1]);
		});
		assertThrows(IOException.class, () -> Nbt.parse(many));

		ByteArrayOutputStream bomb = new ByteArrayOutputStream();
		try (GZIPOutputStream out = new GZIPOutputStream(bomb)) {
			byte[] block = new byte[1024 * 1024];
			for (int i = 0; i <= Nbt.MAX_SIZE / block.length; i++) out.write(block);
		}
		assertThrows(IOException.class, () -> Nbt.parse(bomb.toByteArray()));
	}

	@Test
	void writesANewFileTheWayMinecraftReadsIt() throws IOException {
		Map<String, Object> root = new LinkedHashMap<>();
		root.put("DataVersion", 5141);
		byte[] content = Nbt.of(root).bytes();
		assertEquals(0x1f, content[0]);
		assertEquals(5141, Nbt.number(Nbt.parse(content).root(), "DataVersion", 0));
	}
}
