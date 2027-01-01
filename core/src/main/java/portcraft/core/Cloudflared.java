package portcraft.core;

import java.io.BufferedReader;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.DoubleConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * L'outil officiel de Cloudflare, qui relie ce PC au relais par une connexion sortante :
 * aucun port à ouvrir sur la box, et l'IP de l'hôte n'apparaît nulle part côté ami.
 */
final class Cloudflared {
	static final String DOMAIN = ".trycloudflare.com";

	private static final String VERSION = "2026.12.2";
	private static final String DOWNLOADS = "https://github.com/cloudflare/cloudflared/releases/download/" + VERSION + "/";
	private static final Pattern URL = Pattern.compile("https://([a-z0-9-]+)\\.trycloudflare\\.com");
	private static final String CONNECTED = "Registered tunnel connection";
	/** Le serveur de Cloudflare par où passe le tunnel. */
	private static final Pattern EDGE = Pattern.compile(CONNECTED + ".* ip=([0-9a-fA-F.:]+)");
	private static final String REFUSED = "status 429";
	private static final int DOWNLOAD_TIMEOUT = 30_000;

	/** Fichier à télécharger et empreinte SHA-256 publiée par Cloudflare pour cette version. */
	private record Asset(String name, String sha256) {
		boolean archive() {
			return name.endsWith(".tgz");
		}
	}

	private final Process process;
	private final Path pidFile;
	private final Thread hook;
	private final CompletableFuture<String> tunnel;

	private Cloudflared(Process process, Path pidFile, CompletableFuture<String> tunnel) {
		this.process = process;
		this.pidFile = pidFile;
		this.tunnel = tunnel;
		this.hook = new Thread(process::destroyForcibly, "portcraft-arret");
		Runtime.getRuntime().addShutdownHook(hook);
	}

	// ---- Téléchargement ----

	/** Renvoie l'outil prêt à lancer. Il n'est téléchargé qu'une fois, puis revérifié à chaque partage. */
	static Path install(Path directory, DoubleConsumer progress) throws IOException {
		Asset asset = assetFor(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
		Files.createDirectories(directory);
		Path file = directory.resolve(VERSION + "-" + asset.name);
		if (!Files.exists(file) || !sha256(file).equals(asset.sha256)) download(asset, file, progress);
		if (!asset.archive()) {
			file.toFile().setExecutable(true);
			return file;
		}
		Path program = directory.resolve(VERSION + "-cloudflared");
		extractSingleFile(file, program);
		return program;
	}

	private static Asset assetFor(String os, String arch) throws PortcraftException {
		String system = os.toLowerCase(Locale.ROOT);
		boolean arm = arch.equals("aarch64") || arch.equals("arm64");
		boolean x64 = arch.equals("amd64") || arch.equals("x86_64");
		if (system.startsWith("windows") && (x64 || arm)) {
			return new Asset("cloudflared-windows-amd64.exe", "6957105acaf646bd45a85f651057bde93738a7124dc41d6324f8abfe530a7264");
		}
		if (system.startsWith("mac")) {
			return arm
					? new Asset("cloudflared-darwin-arm64.tgz", "9a01239dc2fbdb1af4b7ea7230db612069ae2e6a2ca4466ee70e18b04b7156e3")
					: new Asset("cloudflared-darwin-amd64.tgz", "f64432dc7b116f78f70853900cc2bb2fd8bc2d9b38acd704b23dcdce2cacfa97");
		}
		if (system.startsWith("linux") && (x64 || arm)) {
			return arm
					? new Asset("cloudflared-linux-arm64", "4dcab96c353485a9b7f3919c2762f2875560553469460c821a696b6f16e2d947")
					: new Asset("cloudflared-linux-amd64", "758796d8fdea3c095a6899865e50a7a80b99d12d63a6e0e881ac14dcb1da51c2");
		}
		throw new PortcraftException(PortcraftException.Reason.UNSUPPORTED_SYSTEM, os + " " + arch);
	}

	private static void download(Asset asset, Path target, DoubleConsumer progress) throws IOException {
		Path partial = Files.createTempFile(target.getParent(), "telechargement-", ".part");
		try {
			HttpURLConnection request = (HttpURLConnection) URI.create(DOWNLOADS + asset.name).toURL().openConnection();
			request.setConnectTimeout(DOWNLOAD_TIMEOUT);
			request.setReadTimeout(DOWNLOAD_TIMEOUT);
			try {
				if (request.getResponseCode() != 200) throw new IOException("réponse HTTP " + request.getResponseCode());
				long total = request.getContentLengthLong();
				try (InputStream in = request.getInputStream(); OutputStream out = Files.newOutputStream(partial)) {
					byte[] buffer = new byte[64 * 1024];
					long done = 0;
					int read;
					while ((read = in.read(buffer)) >= 0) {
						if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("partage arrêté");
						out.write(buffer, 0, read);
						done += read;
						if (total > 0) progress.accept((double) done / total);
					}
				}
			} finally {
				request.disconnect();
			}
			// Sur le fichier écrit, et non sur ce qui a été reçu : c'est lui qui sera lancé.
			if (!sha256(partial).equals(asset.sha256)) {
				throw new PortcraftException(PortcraftException.Reason.CHECKSUM_MISMATCH, asset.name);
			}
			Replace.move(partial, target);
		} catch (PortcraftException e) {
			throw e;
		} catch (IOException e) {
			throw new PortcraftException(PortcraftException.Reason.DOWNLOAD_FAILED, asset.name, e);
		} finally {
			Files.deleteIfExists(partial);
		}
	}

	/** Les archives macOS ne contiennent qu'un fichier : lire son en-tête tar suffit. */
	static void extractSingleFile(Path archive, Path target) throws IOException {
		Path partial = Files.createTempFile(target.toAbsolutePath().getParent(), "extraction-", ".part");
		try (InputStream in = new GZIPInputStream(Files.newInputStream(archive), 64 * 1024)) {
			byte[] header = in.readNBytes(512);
			if (header.length != 512) throw new EOFException("archive incomplète");
			long size = Long.parseLong(new String(header, 124, 12, StandardCharsets.US_ASCII).replace("\0", "").trim(), 8);
			try (OutputStream out = Files.newOutputStream(partial)) {
				byte[] buffer = new byte[64 * 1024];
				while (size > 0) {
					int read = in.read(buffer, 0, (int) Math.min(buffer.length, size));
					if (read < 0) throw new EOFException("archive incomplète");
					out.write(buffer, 0, read);
					size -= read;
				}
			}
			partial.toFile().setExecutable(true);
			Replace.move(partial, target);
		} finally {
			Files.deleteIfExists(partial);
		}
	}

	private static String sha256(Path file) throws IOException {
		try (DigestInputStream in = new DigestInputStream(Files.newInputStream(file), sha256())) {
			byte[] buffer = new byte[256 * 1024];
			while (in.read(buffer) >= 0) { }
			return HexFormat.of().formatHex(in.getMessageDigest().digest());
		}
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	// ---- Exécution ----

	static Cloudflared start(Path program, Path directory, int gatePort) throws IOException {
		stopLeftovers(directory);
		// Une configuration vide, pour ignorer celle d'un éventuel autre usage de cloudflared sur ce PC.
		Path config = directory.resolve("cloudflared.yml");
		Files.writeString(config, "{}\n");
		ProcessBuilder builder = new ProcessBuilder(List.of(program.toAbsolutePath().toString(),
				"tunnel", "--config", config.toAbsolutePath().toString(), "--no-autoupdate",
				"--metrics", "127.0.0.1:0", "--url", "http://127.0.0.1:" + gatePort));
		builder.environment().keySet().removeIf(name -> name.startsWith("TUNNEL_"));
		builder.directory(directory.toFile()).redirectErrorStream(true);

		Process process = builder.start();
		try {
			process.getOutputStream().close();
			CompletableFuture<String> tunnel = new CompletableFuture<>();
			Path pidFile = directory.resolve("session-" + ProcessHandle.current().pid() + ".pid");
			Files.writeString(pidFile, Long.toString(process.pid()));
			Cloudflared running = new Cloudflared(process, pidFile, tunnel);
			Thread.ofPlatform().daemon().name("portcraft-tunnel").start(() -> watch(process, tunnel));
			return running;
		} catch (IOException | RuntimeException | Error e) {
			process.destroyForcibly();
			throw e;
		}
	}

	/** Lit la sortie en continu, sinon le programme finirait par se bloquer. Rien n'est recopié dans le journal du jeu. */
	private static void watch(Process process, CompletableFuture<String> tunnel) {
		String name = null;
		InetAddress edge = null;
		String lastLine = "arrêt immédiat";
		try (BufferedReader out = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
			String line;
			while ((line = out.readLine()) != null) {
				// Il peut en changer en cours de partage.
				Matcher through = EDGE.matcher(line);
				if (through.find()) EdgePing.CLOUDFLARE.through(edge = InetAddress.getByName(through.group(1)));
				if (tunnel.isDone()) continue;
				Matcher url = URL.matcher(line);
				if (name == null && url.find() && !url.group(1).equals("api")) name = url.group(1);
				if (!line.isBlank() && !line.contains(" INF ")) lastLine = line;
				if (name != null && line.contains(CONNECTED)) tunnel.complete(name);
			}
		} catch (IOException ignored) {
			// Le programme s'est arrêté.
		}
		if (edge != null) EdgePing.CLOUDFLARE.leave(edge);
		tunnel.completeExceptionally(new PortcraftException(lastLine.contains(REFUSED)
				? PortcraftException.Reason.TUNNEL_BUSY : PortcraftException.Reason.TUNNEL_FAILED, lastLine));
	}

	/** Attend que le tunnel soit relié au relais et renvoie son nom. */
	String awaitTunnel(Duration timeout) throws IOException {
		try {
			return tunnel.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
		} catch (ExecutionException e) {
			throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause());
		} catch (TimeoutException e) {
			throw new PortcraftException(PortcraftException.Reason.TUNNEL_FAILED, "aucune réponse du relais", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrompu", e);
		}
	}

	CompletableFuture<Process> onExit() {
		return process.onExit();
	}

	void stop() {
		process.destroyForcibly();
		try {
			Runtime.getRuntime().removeShutdownHook(hook);
		} catch (IllegalStateException ignored) {
			// Le jeu est déjà en train de se fermer.
		}
		try {
			// Un partage relancé aussitôt a pu y inscrire son propre tunnel.
			if (Files.exists(pidFile) && Files.readString(pidFile).equals(Long.toString(process.pid()))) Files.delete(pidFile);
		} catch (IOException ignored) {
			// Sera nettoyé au prochain partage.
		}
	}

	/** Si le jeu a planté pendant un partage, son tunnel tourne peut-être encore : on l'arrête, et lui seul. */
	static void stopLeftovers(Path directory) throws IOException {
		if (!Files.isDirectory(directory)) return;
		try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "session-*.pid")) {
			for (Path file : files) {
				String owner = file.getFileName().toString().replaceAll("\\D", "");
				if (ProcessHandle.of(Long.parseLong(owner)).isPresent()) continue;
				try {
					ProcessHandle.of(Long.parseLong(Files.readString(file).trim()))
							.filter(handle -> handle.info().command()
									.map(command -> Path.of(command).toAbsolutePath().startsWith(directory.toAbsolutePath())).orElse(false))
							.ifPresent(ProcessHandle::destroyForcibly);
				} catch (NumberFormatException ignored) {
					// Fichier abîmé : il suffit de le supprimer.
				}
				Files.deleteIfExists(file);
			}
		}
	}
}
