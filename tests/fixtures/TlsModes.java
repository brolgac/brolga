import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import javax.net.ssl.HandshakeCompletedListener;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * The mode and the protocols of a socket: what each state takes, what a socket in server mode does
 * without a key, and what a list of protocols leaves of the handshake.
 */
public class TlsModes {
    static final SSLSocketFactory FACTORY = (SSLSocketFactory) SSLSocketFactory.getDefault();
    static InetAddress loopback;
    static int echo;
    static ServerSocket plain;

    interface Action {
        Object run() throws Exception;
    }

    /** The class of a failure of ours to make, and the message only where it is the JVM's. */
    static void print(String name, Action action) {
        System.out.println(name + ": " + said(action));
    }

    static String said(Action action) {
        String said;
        try {
            Object value = action.run();
            said = value instanceof String[] array ? Arrays.toString(array) : String.valueOf(value);
        } catch (IllegalArgumentException refused) {
            said = "IllegalArgumentException " + refused.getMessage();
        } catch (SocketTimeoutException late) {
            said = "SocketTimeoutException";
        } catch (IOException failed) {
            said = "IOException";
        } catch (Exception failed) {
            said = failed.getClass().getName();
        }
        return said;
    }

    static SSLSocket unconnected() throws IOException {
        return (SSLSocket) FACTORY.createSocket();
    }

    static SSLSocket connected() throws IOException {
        return (SSLSocket) FACTORY.createSocket(loopback, echo);
    }

    /** Sets the mode to what it is, then to the other and back. */
    static void modes(String state, SSLSocket socket) {
        boolean mode = socket.getUseClientMode();
        print(state + ", same mode", () -> {
            socket.setUseClientMode(mode);
            return socket.getUseClientMode();
        });
        print(state + ", other mode", () -> {
            socket.setUseClientMode(!mode);
            return socket.getUseClientMode();
        });
        print(state + ", mode back", () -> {
            socket.setUseClientMode(mode);
            return socket.getUseClientMode();
        });
    }

    static void lists() throws Exception {
        var fresh = unconnected();
        print("client mode", fresh::getUseClientMode);
        print("supported", fresh::getSupportedProtocols);
        print("enabled", fresh::getEnabledProtocols);
        print("parameters", () -> fresh.getSSLParameters().getProtocols());
        print("parameters are new", () -> fresh.getSSLParameters() != fresh.getSSLParameters());
        String[][] given = {
            null, {}, {null}, {"x"}, {"TLSv1.3", "x"}, {"tlsv1.3"}, {" TLSv1.3"}, {""},
            {"TLS"}, {"SSLv2"}, {"DTLSv1.3"}, {"TLSv1.3", null}, {"TLSv1.3"}, {"TLSv1.2"},
            {"TLSv1.3", "TLSv1.3"}, {"TLSv1.2", "TLSv1.3"}, {"TLSv1.1"}, {"TLSv1"}, {"SSLv3"},
            {"SSLv2Hello"}, {"DTLSv1.2"}, {"DTLSv1.0"}, {"NONE"}, {"SSLv3", "TLSv1.3"},
        };
        for (String[] list : given) {
            var socket = unconnected();
            print("set " + Arrays.toString(list), () -> {
                socket.setEnabledProtocols(list);
                return "taken";
            });
            print("  left", socket::getEnabledProtocols);
            var other = unconnected();
            print("  through parameters", () -> {
                var parameters = new SSLParameters();
                parameters.setProtocols(list);
                other.setSSLParameters(parameters);
                return other.getEnabledProtocols();
            });
            print("  read back", () -> other.getSSLParameters().getProtocols());
        }
        var kept = unconnected();
        String[] list = {"TLSv1.3"};
        kept.setEnabledProtocols(list);
        list[0] = "TLSv1.2";
        print("copied in", kept::getEnabledProtocols);
        kept.getEnabledProtocols()[0] = "x";
        print("copied out", kept::getEnabledProtocols);
        print("no parameters", () -> {
            kept.setSSLParameters(null);
            return "taken";
        });
        kept.setSSLParameters(new SSLParameters());
        print("empty parameters", kept::getEnabledProtocols);
        kept.setUseClientMode(false);
        print("list in server mode", kept::getEnabledProtocols);
        kept.close();
        kept.setEnabledProtocols(new String[] {"TLSv1.2"});
        print("list once closed", kept::getEnabledProtocols);
        kept.setSSLParameters(new SSLParameters());
        print("parameters once closed", () -> kept.getSSLParameters().getProtocols());
    }

    static void handshake(String name, SSLSocket socket) {
        print(name, () -> {
            socket.startHandshake();
            return socket.getSession().getProtocol();
        });
        modes(name, socket);
    }

    static void states() throws Exception {
        modes("unconnected", unconnected());
        var closed = unconnected();
        closed.close();
        modes("closed unconnected", closed);
        print("handshake unconnected", () -> {
            var socket = unconnected();
            try {
                socket.startHandshake();
            } finally {
                modes("after that", socket);
            }
            return "done";
        });
        try (var socket = connected()) {
            modes("connected", socket);
            socket.getInputStream();
            socket.getOutputStream();
            socket.getSSLParameters();
            modes("streams taken", socket);
            socket.close();
            modes("closed connected", socket);
        }
        var done = connected();
        handshake("handshaken", done);
        done.setEnabledProtocols(new String[] {"TLSv1.2"});
        print("list after the handshake", done::getEnabledProtocols);
        print("session after the list", () -> done.getSession().getProtocol());
        done.close();
        modes("handshaken and closed", done);
        try (var written = connected()) {
            written.getOutputStream().write(1);
            modes("after a write", written);
        }
        try (var asked = connected()) {
            asked.getSession();
            modes("after getSession", asked);
        }
        String[][] lists = {
            {"TLSv1.2"}, {"TLSv1.3"}, {"TLSv1.2", "TLSv1.3"}, {"SSLv2Hello", "TLSv1.3", "TLSv1.1"},
            {"TLSv1.1"}, {"NONE"}, {},
        };
        for (String[] list : lists) {
            var before = unconnected();
            before.setEnabledProtocols(list);
            before.connect(new InetSocketAddress(loopback, echo));
            handshake("list before connect " + Arrays.toString(list), before);
            before.close();
            var between = connected();
            var parameters = between.getSSLParameters();
            parameters.setProtocols(list);
            between.setSSLParameters(parameters);
            handshake("list once connected " + Arrays.toString(list), between);
            between.close();
            var layered = (SSLSocket) FACTORY.createSocket(
                    new Socket(loopback, echo), "localhost", echo, true);
            layered.setEnabledProtocols(list);
            handshake("list on a layered socket " + Arrays.toString(list), layered);
            layered.close();
        }
        try (var changed = connected()) {
            changed.setEnabledProtocols(new String[] {"TLSv1.1"});
            changed.setEnabledProtocols(new String[] {"TLSv1.3"});
            changed.setEnabledProtocols(new String[] {"TLSv1.2"});
            handshake("list widened again", changed);
        }
        try (var socket = (SSLSocket) FACTORY.createSocket(loopback, echo)) {
            socket.setUseClientMode(false);
            socket.setUseClientMode(true);
            handshake("there and back", socket);
        }
    }

    /** A connection that fails after its handshake has still begun. */
    static void cut() throws Exception {
        int port = Integer.parseInt(System.getenv("TLS_TRUNCATE_PORT"));
        try (var socket = (SSLSocket) FACTORY.createSocket(loopback, port)) {
            socket.getOutputStream().write(1);
            try {
                var input = socket.getInputStream();
                while (input.read() >= 0) {
                    // What came before the cut.
                }
            } catch (SSLException cut) {
                // However the stream ends, the connection is past its handshake.
            }
            modes("cut after the handshake", socket);
        }
    }

    /** A handshake that waits for a silent peer, seen from here and from another thread. */
    static void waiting() throws Exception {
        try (var socket = (SSLSocket) FACTORY.createSocket(loopback, plain.getLocalPort());
                var peer = plain.accept()) {
            var thread = new Thread(() -> print("waiting handshake ends", () -> {
                socket.startHandshake();
                return "done";
            }));
            thread.start();
            peer.getInputStream().read();
            modes("during the handshake", socket);
            socket.setEnabledProtocols(new String[] {});
            print("list during the handshake", socket::getEnabledProtocols);
            peer.shutdownOutput();
            thread.join();
            modes("failed during", socket);
        }
        try (var socket = (SSLSocket) FACTORY.createSocket(loopback, plain.getLocalPort());
                var peer = plain.accept()) {
            socket.setSoTimeout(300);
            print("time limit", () -> {
                socket.startHandshake();
                return "done";
            });
            modes("after the time limit", socket);
            socket.setEnabledProtocols(new String[] {});
            print("retried", () -> {
                socket.startHandshake();
                return "done";
            });
            socket.close();
            modes("closed while waiting", socket);
        }
    }

    /** A socket in server mode against a peer that does one thing; no key, so none of them ends well. */
    static void server(String name, String does, String trigger, int limit) throws Exception {
        try (var socket = (SSLSocket) FACTORY.createSocket(loopback, plain.getLocalPort());
                var peer = plain.accept()) {
            socket.setUseClientMode(false);
            socket.setSoTimeout(limit);
            String[] theirs = {null};
            var client = new Thread(() -> {
                if (does.startsWith("hello")) {
                    theirs[0] = said(() -> {
                        var tls = (SSLSocket) FACTORY.createSocket(peer, "localhost", echo, false);
                        if (does.equals("hello 1.2")) {
                            tls.setEnabledProtocols(new String[] {"TLSv1.2"});
                        }
                        tls.startHandshake();
                        return "done";
                    });
                }
            });
            switch (does) {
                case "close" -> peer.close();
                case "half" -> peer.shutdownOutput();
                case "http" -> peer.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".getBytes());
                case "junk" -> peer.getOutputStream().write(new byte[] {22, 3, 3, 0, 4, 99, 0, 0, 0});
                default -> {}
            }
            client.start();
            String ours = said(() -> {
                try {
                    return switch (trigger) {
                        case "read" -> socket.getInputStream().read();
                        case "write" -> {
                            socket.getOutputStream().write(1);
                            yield "wrote";
                        }
                        case "session" -> {
                            var session = socket.getSession();
                            yield session.getCipherSuite() + " " + session.getProtocol() + " "
                                    + session.isValid();
                        }
                        default -> {
                            socket.startHandshake();
                            yield "done";
                        }
                    };
                } catch (SSLException refused) {
                    return "SSLException";
                }
            });
            client.join();
            System.out.println(name + ": " + ours);
            if (theirs[0] != null) {
                System.out.println("  the peer's handshake: " + theirs[0]);
            }
            print("  again", () -> {
                socket.startHandshake();
                return "done";
            });
            print("  read", () -> socket.getInputStream().read());
            print("  write", () -> {
                socket.getOutputStream().write(1);
                return "wrote";
            });
            print("  client mode", socket::getUseClientMode);
            modes("  after", socket);
            socket.close();
            // A peer that is still waited for gets two alerts from the JVM's close, and none from ours.
            if (does.equals("junk")) {
                peer.setSoTimeout(5000);
                print("  the peer got", () -> HexFormat.of().formatHex(peer.getInputStream().readAllBytes()));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        echo = Integer.parseInt(System.getenv("TLS_ECHO_PORT"));
        plain = new ServerSocket(0, 50, loopback);
        lists();
        states();
        cut();
        waiting();
        server("ClientHello", "hello", "handshake", 0);
        server("ClientHello of 1.2, read", "hello 1.2", "read", 0);
        server("ClientHello, write", "hello", "write", 0);
        server("ClientHello, getSession", "hello", "session", 0);
        server("closed", "close", "handshake", 0);
        server("closed, getSession", "close", "session", 0);
        server("half closed", "half", "handshake", 0);
        server("HTTP", "http", "handshake", 0);
        server("junk", "junk", "handshake", 0);
        server("nothing", "nothing", "handshake", 300);
        server("nothing, read", "nothing", "read", 300);
        server("nothing, write", "nothing", "write", 300);
        plain.close();
    }
}

/**
 * Under a configuration that leaves out the version that is the argument, no list brings it back.
 * Only our library reads that configuration, so a JVM has nothing to check here.
 */
class TlsModesRules {
    public static void main(String[] args) throws Exception {
        if (!System.getProperty("java.vm.name").equals("brolgac")) {
            return;
        }
        String left = args[0].equals("TLSv1.2") ? "TLSv1.3" : "TLSv1.2";
        int echo = Integer.parseInt(System.getenv("TLS_ECHO_PORT"));
        var loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        try (var socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket(loopback, echo)) {
            socket.setEnabledProtocols(new String[] {args[0]});
            try {
                socket.startHandshake();
                throw new AssertionError("the configuration leaves " + args[0] + " out");
            } catch (SSLException refused) {
                // As the configuration says.
            }
        }
        try (var socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket(loopback, echo)) {
            socket.setEnabledProtocols(new String[] {args[0], left});
            socket.startHandshake();
            String negotiated = socket.getSession().getProtocol();
            if (!negotiated.equals(left)) {
                throw new AssertionError("negotiated " + negotiated);
            }
        }
    }
}
