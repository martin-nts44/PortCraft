package portcraft.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * La fiche que l'hôte montre à un ami accepté, avant qu'il entre. Son contenu ne regarde que ceux qui l'écrivent et la lisent :
 * ici, ce sont des octets, compressés et envoyés en morceaux.
 */
final class Card {
	static final int MAX_CONTENT = 2 * 1024 * 1024;
	static final int MAX_PACKED = 256 * 1024;

	private Card() {
	}

	/** Taille d'origine, puis contenu compressé. */
	static byte[] pack(byte[] content) {
		if (content.length > MAX_CONTENT) throw new IllegalArgumentException("fiche trop longue");
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes(ByteBuffer.allocate(Integer.BYTES).putInt(content.length).array());
		Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
		try {
			deflater.setInput(content);
			deflater.finish();
			byte[] buffer = new byte[8 * 1024];
			while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer));
		} finally {
			deflater.end();
		}
		if (out.size() > MAX_PACKED) throw new IllegalArgumentException("fiche trop longue une fois compressée");
		return out.toByteArray();
	}

	/** Une longueur annoncée trop courte ne sert à rien à qui voudrait remplir la mémoire : on n'écrit jamais au-delà. */
	static byte[] unpack(byte[] packed) throws IOException {
		if (packed.length < Integer.BYTES || packed.length > MAX_PACKED) throw broken();
		int length = ByteBuffer.wrap(packed).getInt();
		if (length < 0 || length > MAX_CONTENT) throw broken();
		// Un octet de plus que prévu, pour remarquer un contenu qui déborde.
		byte[] content = new byte[length + 1];
		int size = 0;
		Inflater inflater = new Inflater();
		try {
			inflater.setInput(packed, Integer.BYTES, packed.length - Integer.BYTES);
			while (!inflater.finished()) {
				int read = inflater.inflate(content, size, content.length - size);
				size += read;
				if (size > length || read == 0 && !inflater.finished()) throw broken();
			}
			if (size != length || inflater.getRemaining() > 0) throw broken();
		} catch (DataFormatException e) {
			throw broken();
		} finally {
			inflater.end();
		}
		return Arrays.copyOf(content, length);
	}

	static void send(SecureLink link, byte[] packed) throws IOException {
		link.send(ByteBuffer.allocate(Integer.BYTES).putInt(packed.length).array(), 0, Integer.BYTES);
		for (int at = 0; at < packed.length; at += SecureLink.MAX_PLAIN) link.send(packed, at, Math.min(SecureLink.MAX_PLAIN, packed.length - at));
	}

	static byte[] receive(SecureLink link) throws IOException {
		byte[] header = link.receive();
		if (header == null || header.length != Integer.BYTES) throw broken();
		int length = ByteBuffer.wrap(header).getInt();
		if (length < Integer.BYTES || length > MAX_PACKED) throw broken();
		ByteBuffer packed = ByteBuffer.allocate(length);
		while (packed.hasRemaining()) {
			byte[] part = link.receive();
			if (part == null) throw new PortcraftException(PortcraftException.Reason.INVITE_EXPIRED, "partage arrêté");
			if (part.length > packed.remaining()) throw broken();
			packed.put(part);
		}
		return unpack(packed.array());
	}

	private static PortcraftException broken() {
		return new PortcraftException(PortcraftException.Reason.OTHER_MOD_VERSION, "fiche illisible");
	}
}
