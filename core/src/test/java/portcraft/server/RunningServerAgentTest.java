package portcraft.server;

import static org.junit.jupiter.api.Assertions.*;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.jar.JarFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import portcraft.agent.AgentJar;
import portcraft.agent.StopAtEnd;

class RunningServerAgentTest {
	@TempDir
	Path folder;

	private static StopAtEnd after(String text) {
		return new StopAtEnd(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	void addsAStopHoweverItIsRead() throws IOException {
		assertEquals("say é\nstop\n", new String(after("say é").readAllBytes(), StandardCharsets.UTF_8));

		StringBuilder oneByOne = new StringBuilder();
		StopAtEnd bytes = after("list\n");
		for (int read; (read = bytes.read()) >= 0;) oneByOne.append((char) read);
		assertEquals("list\n\nstop\n", oneByOne.toString());
		assertEquals(-1, bytes.read());
		assertEquals(-1, bytes.read(new byte[4], 0, 4));
		assertEquals(0, bytes.available());

		BufferedReader lines = new BufferedReader(new InputStreamReader(after("list\nsa"), StandardCharsets.UTF_8));
		assertEquals("list", lines.readLine());
		assertEquals("sa", lines.readLine());
		assertEquals("stop", lines.readLine());
		assertNull(lines.readLine());
	}

	@Test
	void respectsTheRulesOfStreams() throws IOException {
		StopAtEnd input = after("ab");
		assertEquals(2, input.available());
		assertEquals(0, input.read(new byte[0], 0, 0));
		byte[] target = new byte[8];
		assertEquals(2, input.read(target, 3, 5));
		assertEquals('a', target[3]);
		assertEquals(3, input.read(target, 0, 3));
		assertEquals(3, input.available());
		assertThrows(IndexOutOfBoundsException.class, () -> input.read(target, 7, 2));
		assertEquals(3, input.read(target, 0, 8));
		assertEquals(-1, input.read(target, 0, 8));
	}

	@Test
	void aBrokenInputIsAnEnd() throws IOException {
		StopAtEnd input = new StopAtEnd(new InputStream() {
			@Override
			public int read() throws IOException {
				throw new IOException("cassée");
			}

			@Override
			public int available() throws IOException {
				throw new IOException("cassée");
			}
		});
		assertEquals(0, input.available());
		assertEquals("\nstop\n", new String(input.readAllBytes(), StandardCharsets.UTF_8));
	}

	@Test
	void writesItsJarOnlyWhenNeeded() throws IOException {
		Path jar = AgentJar.install(folder.resolve("neuf"));
		try (JarFile content = new JarFile(jar.toFile())) {
			assertEquals(StopAtEnd.class.getName(), content.getManifest().getMainAttributes().getValue("Premain-Class"));
			// Une classe interne oubliée ferait échouer tous les serveurs.
			assertEquals(2, content.size());
		}
		FileTime old = FileTime.fromMillis(1_000_000_000_000L);
		Files.setLastModifiedTime(jar, old);
		assertEquals(jar, AgentJar.install(jar.getParent()));
		assertEquals(old, Files.getLastModifiedTime(jar));

		byte[] good = Files.readAllBytes(jar);
		Files.writeString(jar, "abîmé");
		assertEquals(jar, AgentJar.install(jar.getParent()));
		assertArrayEquals(good, Files.readAllBytes(jar));
		try (var files = Files.list(jar.getParent())) {
			assertEquals(1, files.count(), "aucun reste");
		}
	}
}
