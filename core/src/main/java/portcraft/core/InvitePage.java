package portcraft.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * La page que voit un ami en ouvrant le lien d'invitation dans son navigateur : comment installer le mod, et le code à
 * copier. Le code est dans la partie du lien qui suit « # », que les navigateurs n'envoient jamais au serveur :
 * ni le relais ni cette classe ne le reçoivent.
 */
final class InvitePage {
	static final String PATH = "/i";
	private static final String MOD = "/portcraft.jar";
	private static final String MOD_PLACEHOLDER = "data-mod=\"\"";
	private static final String LOADER_PLACEHOLDER = "data-loader=\"\"";

	private InvitePage() {
	}

	/** Répond si la requête concerne la page. Renvoie faux sinon. */
	static boolean serve(String request, OutputStream out, Offer offer) throws IOException {
		Path modJar = offer.modJar();
		if (request.startsWith("GET " + PATH + " ")) {
			String page = read();
			if (modJar != null) page = page.replace(MOD_PLACEHOLDER, "data-mod=\"" + MOD + "\"");
			page = page.replace(LOADER_PLACEHOLDER, "data-loader=\"" + offer.loader() + "\"");
			answer(out, "text/html; charset=utf-8", "", page.getBytes(StandardCharsets.UTF_8));
			return true;
		}
		if (modJar != null && request.startsWith("GET " + MOD + " ")) {
			answer(out, "application/java-archive", "Content-Disposition: attachment; filename=\"portcraft.jar\"\r\n", Files.readAllBytes(modJar));
			return true;
		}
		return false;
	}

	private static void answer(OutputStream out, String type, String extra, byte[] body) throws IOException {
		ByteArrayOutputStream response = new ByteArrayOutputStream(body.length + 700);
		response.writeBytes(("HTTP/1.1 200 OK\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length + "\r\n" + extra
				+ "Cache-Control: no-store\r\nX-Robots-Tag: noindex\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n"
				+ "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; "
				+ "base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\n"
				+ "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
		response.writeBytes(body);
		out.write(response.toByteArray());
		out.flush();
	}

	private static String read() throws IOException {
		try (InputStream in = InvitePage.class.getResourceAsStream("invite.html")) {
			if (in == null) throw new IOException("page absente du jar");
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
