package portcraft.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;

import org.junit.jupiter.api.Test;

class EdgePingTest {
	@Test
	void measuresWithoutWaiting() throws Exception {
		try (ServerSocket server = new ServerSocket(0, 50, HostGate.THIS_PC)) {
			EdgePing ping = new EdgePing("127.0.0.1", server.getLocalPort());
			assertEquals(-1, ping.millis(), "rien n'est mesuré sans qu'on le demande");
			ping.refresh(1_000);
			for (int i = 0; i < 200 && ping.millis() < 0; i++) Thread.sleep(10);
			assertTrue(ping.millis() >= 1 && ping.millis() < 500, "" + ping.millis());
		}
	}

	@Test
	void saysWhenTheServerIsGone() throws IOException {
		int port;
		EdgePing ping;
		try (ServerSocket server = new ServerSocket(0, 50, HostGate.THIS_PC)) {
			port = server.getLocalPort();
			ping = new EdgePing("127.0.0.1", port);
			ping.measure();
			assertTrue(ping.millis() > 0);
		}
		ping.measure();
		assertEquals(-1, ping.millis());
	}

	@Test
	void prefersTheServerOfTheTunnel() throws IOException {
		try (ServerSocket server = new ServerSocket(0, 50, HostGate.THIS_PC)) {
			EdgePing ping = new EdgePing("nulle-part.invalid", server.getLocalPort());
			ping.through(HostGate.THIS_PC);
			ping.measure();
			assertTrue(ping.millis() > 0);
			ping.leave(InetAddress.getByName("127.0.0.2"));
			ping.measure();
			assertTrue(ping.millis() > 0, "un autre tunnel, déjà remplacé");
			ping.leave(HostGate.THIS_PC);
			ping.measure();
			assertEquals(-1, ping.millis());
		}
	}
}
