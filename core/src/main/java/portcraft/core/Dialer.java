package portcraft.core;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Ouvre la connexion chiffrée vers le relais. */
final class Dialer {
	private static final int HTTPS = 443;
	private static final int CONNECT_TIMEOUT = 6_000;
	private static final int HANDSHAKE_TIMEOUT = 15_000;
	/** Interrogés par IP, donc utilisables même si le DNS du fournisseur d'accès bloque le domaine. */
	private static final List<String> PUBLIC_DNS = List.of("https://1.1.1.1/dns-query", "https://8.8.8.8/resolve");
	private static final Pattern IPV4_ANSWER = Pattern.compile("\"data\"\\s*:\\s*\"(\\d{1,3}(?:\\.\\d{1,3}){3})\"");
	private static final Pattern STATUS = Pattern.compile("\"Status\"\\s*:\\s*(\\d+)");

	private Dialer() {
	}

	/** Relie l'ami à l'hôte : une liaison par sens, ouvertes en même temps. Voir {@link Link}. */
	static Link openLink(Invite invite) throws IOException {
		byte[] session = new byte[SecureLink.SESSION_BYTES];
		new SecureRandom().nextBytes(session);
		CompletableFuture<SecureLink> other = new CompletableFuture<>();
		Thread.ofPlatform().daemon().name("portcraft-liaison").start(() -> {
			try {
				other.complete(open(invite, SecureLink.TO_GUEST, session));
			} catch (IOException | RuntimeException e) {
				other.completeExceptionally(e);
			}
		});
		SecureLink toHost;
		try {
			toHost = open(invite, SecureLink.TO_HOST, session);
		} catch (IOException | RuntimeException e) {
			other.thenAccept(SecureLink::close);
			throw e;
		}
		try {
			return new Link(toHost, other.get());
		} catch (ExecutionException e) {
			toHost.close();
			throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause());
		} catch (InterruptedException e) {
			toHost.close();
			other.thenAccept(SecureLink::close);
			Thread.currentThread().interrupt();
			throw new IOException("interrompu", e);
		}
	}

	/**
	 * Vérifie que le tunnel mène bien jusqu'à la porte de l'hôte, sans rejoindre la partie. N'interroge pas le DNS
	 * du système, qui mémoriserait une réponse « introuvable » si le nom vient d'être créé.
	 */
	static void probe(Invite invite) throws IOException {
		open(invite, SecureLink.PROBE, new byte[SecureLink.SESSION_BYTES], relayAddresses(invite.host())).close();
	}

	/** Vrai si les DNS publics connaissent le tunnel, ou s'ils sont injoignables et qu'on ne peut pas savoir. */
	static boolean published(String host) {
		try {
			return !publicLookup(host).isEmpty();
		} catch (IOException e) {
			return true;
		}
	}

	private static SecureLink open(Invite invite, byte purpose, byte[] session) throws IOException {
		IOException systemFailure;
		try {
			return open(invite, purpose, session, List.of(InetAddress.getAllByName(invite.host())));
		} catch (PortcraftException e) {
			throw e;
		} catch (IOException e) {
			systemFailure = e;
		}
		try {
			return open(invite, purpose, session, relayAddresses(invite.host()));
		} catch (PortcraftException e) {
			throw e;
		} catch (IOException e) {
			e.addSuppressed(systemFailure);
			throw new PortcraftException(PortcraftException.Reason.NETWORK, "relais injoignable", e);
		}
	}

	private static SecureLink open(Invite invite, byte purpose, byte[] session, List<InetAddress> addresses) throws IOException {
		Socket socket = dial(invite.host(), addresses);
		try {
			socket.setSoTimeout(HANDSHAKE_TIMEOUT);
			SecureLink link = SecureLink.connect(
					WebSocket.connect(socket, invite.host(), SecureLink.path(invite.secret())), invite.secret(), purpose, session);
			socket.setSoTimeout(0);
			return link;
		} catch (IOException | RuntimeException e) {
			socket.close();
			throw e;
		}
	}

	private static Socket dial(String host, List<InetAddress> addresses) throws IOException {
		IOException failure = new UnknownHostException(host);
		for (InetAddress address : addresses) {
			Socket plain = new Socket();
			try {
				plain.setTcpNoDelay(true);
				plain.setSoLinger(true, 1); // Fermer ne doit pas attendre une écriture bloquée.
				plain.connect(new InetSocketAddress(address, HTTPS), CONNECT_TIMEOUT);
				plain.setSoTimeout(HANDSHAKE_TIMEOUT);
				SSLSocket secure = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
						.createSocket(plain, host, HTTPS, true);
				SSLParameters parameters = secure.getSSLParameters();
				parameters.setEndpointIdentificationAlgorithm("HTTPS");
				secure.setSSLParameters(parameters);
				secure.startHandshake();
				return secure;
			} catch (IOException e) {
				plain.close();
				failure = e;
			}
		}
		throw failure;
	}

	/**
	 * Adresses du relais selon un DNS public. Si le nom du tunnel n'y est pas (encore, ou plus), celles du domaine
	 * parent mènent au même relais, qui saura dire si le tunnel existe.
	 */
	private static List<InetAddress> relayAddresses(String host) throws IOException {
		String parent = "api" + Cloudflared.DOMAIN;
		try {
			List<InetAddress> addresses = publicLookup(host);
			return addresses.isEmpty() ? publicLookup(parent) : addresses;
		} catch (PortcraftException publicDnsBlocked) {
			return List.of(InetAddress.getAllByName(parent));
		}
	}

	private static List<InetAddress> publicLookup(String host) throws IOException {
		IOException failure = null;
		try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
			for (String server : PUBLIC_DNS) {
				HttpRequest request = HttpRequest.newBuilder(URI.create(server + "?name=" + host + "&type=A"))
						.header("Accept", "application/dns-json").timeout(Duration.ofSeconds(6)).build();
				try {
					HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
					Matcher status = STATUS.matcher(response.body());
					if (response.statusCode() != 200 || !status.find()) throw new IOException("réponse DNS invalide");
					List<InetAddress> found = new ArrayList<>();
					Matcher answers = IPV4_ANSWER.matcher(response.body());
					while (answers.find()) found.add(InetAddress.getByName(answers.group(1)));
					return found;
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new IOException("interrompu", e);
				} catch (IOException e) {
					failure = e;
				}
			}
		}
		throw new PortcraftException(PortcraftException.Reason.NETWORK, "aucun DNS joignable", failure);
	}
}
