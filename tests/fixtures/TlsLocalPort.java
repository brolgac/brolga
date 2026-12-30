import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import javax.net.SocketFactory;
import javax.net.ssl.SSLSocketFactory;

/** socketio.c reports whether each client already has a local port when it calls connect. */
public class TlsLocalPort {
    public static void main(String[] args) throws Exception {
        SocketFactory factory = SSLSocketFactory.getDefault();
        InetAddress loop = InetAddress.getByName("127.0.0.1");
        try (ServerSocket server = new ServerSocket(0, 4, loop)) {
            server.setSoTimeout(10_000);
            int port = server.getLocalPort();
            for (int way = 0; way < 4; way++) {
                try (Socket client = switch (way) {
                    case 0 -> factory.createSocket("127.0.0.1", port);
                    case 1 -> factory.createSocket(loop, port);
                    case 2 -> factory.createSocket("127.0.0.1", port, loop, 0);
                    default -> factory.createSocket(loop, port, loop, 0);
                }; Socket peer = server.accept()) {
                    if (peer.getPort() != client.getLocalPort() || client.getPort() != port) {
                        throw new AssertionError("wrong peer");
                    }
                }
            }
        }
    }
}
