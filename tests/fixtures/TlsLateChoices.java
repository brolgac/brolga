import java.io.IOException;
import java.io.DataInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.concurrent.CountDownLatch;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * What a program may still choose once a socket is in use: the engine of a factory's socket, the
 * list while a handshake waits, and the property that the default list comes from.
 */
public class TlsLateChoices {
    static final SSLSocketFactory FACTORY = (SSLSocketFactory) SSLSocketFactory.getDefault();
    static InetAddress loopback;

    static int port(String name) {
        return Integer.parseInt(System.getenv("TLS_" + name + "_PORT"));
    }

    static void pump(InputStream in, OutputStream out) {
        try {
            in.transferTo(out);
        } catch (IOException ended) {
            // One side has closed.
        }
    }

    static void daemon(Runnable run) {
        var thread = new Thread(run);
        thread.setDaemon(true);
        thread.start();
    }

    /** What the factory of an HTTPS connection does to its socket before it hands it out. */
    interface Choice {
        void of(SSLSocket socket) throws IOException;
    }

    static SSLSocketFactory choosing(Choice choice) {
        return new SSLSocketFactory() {
            @Override
            public Socket createSocket(Socket socket, String host, int port, boolean close)
                    throws IOException {
                var tls = (SSLSocket) FACTORY.createSocket(socket, host, port, close);
                choice.of(tls);
                return tls;
            }

            @Override public String[] getDefaultCipherSuites() { return new String[0]; }
            @Override public String[] getSupportedCipherSuites() { return new String[0]; }
            @Override public Socket createSocket(String h, int p) { throw new AssertionError(); }
            @Override public Socket createSocket(String h, int p, InetAddress l, int q) {
                throw new AssertionError();
            }
            @Override public Socket createSocket(InetAddress a, int p) {
                throw new AssertionError();
            }
            @Override public Socket createSocket(InetAddress a, int p, InetAddress l, int q) {
                throw new AssertionError();
            }
        };
    }

    /** Tries the handshake for a moment, so that its first message is on the wire. */
    static void begin(SSLSocket socket) throws IOException {
        socket.setSoTimeout(300);
        try {
            socket.startHandshake();
        } catch (SocketTimeoutException slow) {
            System.out.println("the handshake waits");
        }
        socket.setSoTimeout(5000);
    }

    /** Accepts a tunnel, drops as many TLS records as said and passes on the rest. */
    static void proxy(ServerSocket listening, int target, int dropped) {
        try {
            Socket client = listening.accept();
            var in = new DataInputStream(client.getInputStream());
            int seen = 0;
            while (seen != 0x0d0a0d0a) {
                seen = seen << 8 | in.readUnsignedByte();
            }
            client.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".getBytes());
            for (int i = 0; i < dropped; i++) {
                in.skipNBytes(3);
                in.skipNBytes(in.readUnsignedShort());
            }
            var server = new Socket(loopback, target);
            daemon(() -> {
                try {
                    pump(in, server.getOutputStream());
                } catch (IOException ended) {
                    // As above.
                }
            });
            pump(server.getInputStream(), client.getOutputStream());
        } catch (IOException ended) {
            // The client has given up.
        }
    }

    /** A connection with a verifier of the program's, through a tunnel to a TLS 1.2 peer. */
    static void https(String name, int dropped, Choice choice) throws IOException {
        int target = port("ENDED12");
        try (var listening = new ServerSocket(0, 5, loopback)) {
            daemon(() -> proxy(listening, target, dropped));
            var through = new Proxy(Proxy.Type.HTTP,
                    new InetSocketAddress(loopback, listening.getLocalPort()));
            var connection = (HttpsURLConnection) URI.create("https://localhost:" + target + "/")
                    .toURL().openConnection(through);
            connection.setSSLSocketFactory(choosing(choice));
            connection.setHostnameVerifier((host, session) -> false);
            connection.setReadTimeout(1000);
            try {
                connection.connect();
                System.out.println(name + ": "
                        + connection.getSSLSession().orElseThrow().getProtocol());
            } catch (IOException refused) {
                System.out.println(name + ": refused");
            }
            connection.disconnect();
        }
    }

    static void engines() throws IOException {
        https("swapped after it began", 1, socket -> {
            socket.setEnabledProtocols(new String[] {"TLSv1.3"});
            begin(socket);
        });
        https("list of a socket not begun", 0,
                socket -> socket.setEnabledProtocols(new String[] {"TLSv1.3"}));
        https("other list of a socket not begun", 0,
                socket -> socket.setEnabledProtocols(new String[] {"TLSv1.2"}));
        https("server mode of a socket not begun", 0, socket -> socket.setUseClientMode(false));
    }

    static void heldMonitor() throws Exception {
        try (var socket = (SSLSocket) FACTORY.createSocket(loopback, port("ECHO"))) {
            var other = new Thread(() -> {
                try {
                    socket.startHandshake();
                } catch (IOException failed) {
                    System.out.println("IOException");
                }
            });
            other.setDaemon(true);
            synchronized (socket) {
                other.start();
                other.join(30_000);
                System.out.println("a handshake waits for the socket's monitor: " + other.isAlive());
            }
        }
    }

    static void versions(String listed, String peer) throws IOException {
        try (var socket = (SSLSocket) FACTORY.createSocket(loopback, port(peer))) {
            socket.setEnabledProtocols(new String[] {listed});
            try {
                socket.startHandshake();
                System.out.println(listed + " to " + peer + ": " + socket.getSession().getProtocol());
            } catch (IOException refused) {
                System.out.println(listed + " to " + peer + ": refused");
            }
        }
    }

    /** The peer's answers are held back until the first handshake has timed out. */
    static void pending(String name, String peer, String[] before, String[] during)
            throws Exception {
        var release = new CountDownLatch(1);
        try (var relay = new ServerSocket(0, 5, loopback)) {
            daemon(() -> {
                try {
                    Socket client = relay.accept();
                    var server = new Socket(loopback, port(peer));
                    daemon(() -> {
                        try {
                            pump(client.getInputStream(), server.getOutputStream());
                        } catch (IOException ended) {
                            // As above.
                        }
                    });
                    release.await();
                    pump(server.getInputStream(), client.getOutputStream());
                } catch (IOException | InterruptedException failed) {
                    System.out.println("relay: " + failed.getClass().getName());
                }
            });
            try (var socket = (SSLSocket) FACTORY.createSocket(loopback, relay.getLocalPort())) {
                if (before != null) {
                    socket.setEnabledProtocols(before);
                }
                begin(socket);
                if (during != null) {
                    socket.setEnabledProtocols(during);
                }
                System.out.println(name + ", client mode " + socket.getUseClientMode()
                        + ", enabled " + String.join(",", socket.getEnabledProtocols()));
                release.countDown();
                try {
                    socket.startHandshake();
                    System.out.println(name + ": " + socket.getSession().getProtocol());
                } catch (IOException refused) {
                    System.out.println(name + ": refused");
                }
            }
        }
    }

    static void defaults(String name) throws Exception {
        try (var socket = (SSLSocket) FACTORY.createSocket(loopback, port("ENDED12"))) {
            System.out.println(name + " enabled " + String.join(",", socket.getEnabledProtocols()));
            socket.startHandshake();
            System.out.println(name + ": " + socket.getSession().getProtocol());
        }
        System.out.println(name + " of the context "
                + String.join(",", SSLContext.getDefault().getDefaultSSLParameters().getProtocols()));
    }

    /** The list is asked for before any connection, and the property is set after. */
    static void askedFirst() throws Exception {
        try (var socket = (SSLSocket) FACTORY.createSocket()) {
            System.out.println("first enabled " + String.join(",", socket.getEnabledProtocols()));
        }
        System.setProperty("jdk.tls.client.protocols", "TLSv1.3");
        defaults("set after the first list");
    }

    public static void main(String[] args) throws Exception {
        loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        if (args.length > 0) {
            askedFirst();
            return;
        }
        engines();
        heldMonitor();
        versions("TLSv1.3", "ENDED12");
        versions("TLSv1.2", "ONLY13");
        versions("TLSv1.2", "ENDED12");
        versions("TLSv1.3", "ONLY13");
        pending("list narrowed while waiting", "ENDED12", null, new String[] {"TLSv1.3"});
        pending("list set before a timeout", "ECHO", new String[] {"TLSv1.2"}, null);
        defaults("before the property");
        System.setProperty("jdk.tls.client.protocols", "TLSv1.3");
        defaults("after the property");
    }
}

/**
 * A server's side with a system configuration that offers anonymous suites; with an argument, the
 * lists where the property is set before anything of TLS is touched.
 */
class TlsLateChoicesRules {
    static void preset() throws Exception {
        System.setProperty("jdk.tls.client.protocols", "TLSv1.3");
        try (var socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket()) {
            System.out.println("enabled " + String.join(",", socket.getEnabledProtocols()));
        }
        System.out.println("of the context "
                + String.join(",", SSLContext.getDefault().getDefaultSSLParameters().getProtocols()));
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            preset();
            return;
        }
        var loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        int port = Integer.parseInt(System.getenv("TLS_ANONYMOUS_PORT"));
        try (var plain = new Socket(loopback, port)) {
            var socket = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(plain, "localhost", port, false);
            socket.setUseClientMode(false);
            socket.setSoTimeout(30_000);
            try {
                socket.startHandshake();
                System.out.println("accepted");
            } catch (IOException refused) {
                System.out.println("refused");
            }
            try {
                // The peer closes once it has written down what it got.
                plain.getInputStream().readAllBytes();
            } catch (IOException ended) {
                // The failure has closed the transport.
            }
        }
    }
}
