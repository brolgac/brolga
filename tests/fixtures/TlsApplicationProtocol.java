import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;
import java.util.function.BiFunction;
import javax.net.ssl.HandshakeCompletedListener;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** The application protocol of a client socket, which offers none, in every state it can be in. */
public class TlsApplicationProtocol {
    static final BiFunction<SSLSocket, List<String>, String> SELECTOR = (socket, offered) -> {
        throw new AssertionError("a client is never asked to select");
    };

    static void show(String state, SSLSocket socket) {
        var held = socket.getHandshakeApplicationProtocolSelector();
        System.out.println(state + ": " + socket.getApplicationProtocol() + " "
                + socket.getHandshakeApplicationProtocol() + " "
                + (held == null ? "none" : held == SELECTOR ? "set" : "another"));
    }

    static void states(String state, SSLSocket socket) {
        show(state, socket);
        socket.setHandshakeApplicationProtocolSelector(SELECTOR);
        show(state + ", selector set", socket);
        socket.setHandshakeApplicationProtocolSelector(null);
        show(state + ", selector removed", socket);
        socket.setHandshakeApplicationProtocolSelector(SELECTOR);
    }

    interface Action {
        Object run() throws Exception;
    }

    /** A socket of the program's own, which takes the application protocol methods as they are. */
    static class Own extends SSLSocket {
        @Override public String[] getSupportedCipherSuites() { return null; }
        @Override public String[] getEnabledCipherSuites() { return null; }
        @Override public void setEnabledCipherSuites(String[] suites) {}
        @Override public String[] getSupportedProtocols() { return null; }
        @Override public String[] getEnabledProtocols() { return null; }
        @Override public void setEnabledProtocols(String[] protocols) {}
        @Override public SSLSession getSession() { return null; }
        @Override public void addHandshakeCompletedListener(HandshakeCompletedListener listener) {}
        @Override public void removeHandshakeCompletedListener(HandshakeCompletedListener listener) {}
        @Override public void startHandshake() {}
        @Override public void setUseClientMode(boolean client) {}
        @Override public boolean getUseClientMode() { return false; }
        @Override public void setNeedClientAuth(boolean need) {}
        @Override public boolean getNeedClientAuth() { return false; }
        @Override public void setWantClientAuth(boolean want) {}
        @Override public boolean getWantClientAuth() { return false; }
        @Override public void setEnableSessionCreation(boolean enabled) {}
        @Override public boolean getEnableSessionCreation() { return false; }
    }

    static void refused(String name, Action action) {
        try {
            System.out.println(name + ": " + action.run());
        } catch (Exception failed) {
            System.out.println(name + ": " + failed.getClass().getName() + " " + failed.getMessage());
        }
    }

    static void ownSocket() throws IOException {
        SSLSocket socket = new Own();
        BiFunction<SSLSocket, List<String>, String> selector = (s, offered) -> "";
        for (int round = 0; round < 2; round++) {
            refused("protocol", socket::getApplicationProtocol);
            refused("handshake protocol", socket::getHandshakeApplicationProtocol);
            refused("selector", socket::getHandshakeApplicationProtocolSelector);
            refused("set selector", () -> {
                socket.setHandshakeApplicationProtocolSelector(selector);
                return "done";
            });
            refused("set no selector", () -> {
                socket.setHandshakeApplicationProtocolSelector(null);
                return "done";
            });
            socket.close();
        }
    }

    public static void main(String[] args) throws Exception {
        var loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        int echo = Integer.parseInt(System.getenv("TLS_ECHO_PORT"));
        int distrusted = Integer.parseInt(System.getenv("TLS_DISTRUSTED_PORT"));
        ownSocket();
        var factory = (SSLSocketFactory) SSLSocketFactory.getDefault();

        var socket = (SSLSocket) factory.createSocket();
        states("unconnected", socket);
        socket.connect(new InetSocketAddress(loopback, echo));
        states("connected", socket);
        socket.startHandshake();
        states("handshaken", socket);
        socket.close();
        states("closed", socket);

        var unused = (SSLSocket) factory.createSocket();
        unused.close();
        states("closed unconnected", unused);

        try (var implicit = (SSLSocket) factory.createSocket(loopback, echo)) {
            implicit.getOutputStream().write(1);
            show("after a write", implicit);
        }
        try (var asked = (SSLSocket) factory.createSocket(loopback, echo)) {
            asked.getSession();
            show("after getSession", asked);
        }
        try (var layered = (SSLSocket) factory.createSocket(
                new Socket(loopback, echo), "localhost", echo, true)) {
            show("layered", layered);
            layered.startHandshake();
            show("layered, handshaken", layered);
        }
        try (var refused = (SSLSocket) factory.createSocket(loopback, distrusted)) {
            try {
                refused.startHandshake();
            } catch (IOException failed) {
                System.out.println("handshake failed");
            }
            show("failed", refused);
        }
    }
}
