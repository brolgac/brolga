import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.StandardSocketOptions;
import javax.net.SocketFactory;
import javax.net.ssl.HandshakeCompletedListener;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Every method a client TLS socket takes over from Socket and every way the factory makes one:
 * unconnected, connected, layered and closed. TlsSurfaceRules has what a caller's own transport can
 * make happen.
 */
public class TlsSurface {
    static final boolean COMPILED = System.getProperty("java.vm.name").equals("brolgac");
    static InetAddress loopback;
    static int echo;
    static boolean quiet;

    static void say(String line) {
        if (!quiet) {
            System.out.println(line);
        }
    }


    interface Action {
        Object run() throws Exception;
    }

    static String of(Action action) {
        try {
            return String.valueOf(action.run());
        } catch (Exception failed) {
            return failed.getClass().getSimpleName();
        }
    }

    static void print(String name, Action action) {
        say(name + ": " + of(action));
    }

    static void check(boolean condition, String what) {
        if (!condition) {
            throw new AssertionError(what);
        }
    }

    static void refused(Class<? extends Exception> kind, String what, Action action) {
        try {
            action.run();
        } catch (Exception failed) {
            check(kind.isInstance(failed), what + ": " + failed);
            return;
        }
        throw new AssertionError("not refused: " + what);
    }

    static Object nothing(Step step) throws Exception {
        step.run();
        return "done";
    }

    interface Step {
        void run() throws Exception;
    }

    /** An answer that is ours alone, where the JVM gives another. */
    static void ours(String wanted, Action action) {
        String got = of(action);
        if (COMPILED) {
            check(got.startsWith(wanted), "wanted " + wanted + ", got " + got);
        }
    }

    static SSLSocketFactory factory() {
        return (SSLSocketFactory) SSLSocketFactory.getDefault();
    }

    static ServerSocket listening() throws IOException {
        return new ServerSocket(0, 50, loopback);
    }

    /** Whether the peer of this connection sees its end within the time given. */
    static boolean ends(Socket peer, int millis) throws IOException {
        peer.setSoTimeout(millis);
        try {
            while (peer.getInputStream().read() >= 0) {
            }
            return true;
        } catch (SocketTimeoutException waiting) {
            return false;
        }
    }

    // ---- the methods of a socket ----

    static void state(String when, Socket s) {
        System.out.println(when + ": connected " + s.isConnected() + ", bound " + s.isBound()
                + ", closed " + s.isClosed() + ", input shut " + s.isInputShutdown()
                + ", output shut " + s.isOutputShutdown());
    }

    /** What a socket says of its ends is what its transport says. */
    static void ends(Socket tls, Socket raw) {
        check(tls.getInetAddress() == raw.getInetAddress(), "getInetAddress");
        check(tls.getPort() == raw.getPort(), "getPort");
        check(tls.getLocalPort() == raw.getLocalPort(), "getLocalPort");
        check(tls.getLocalAddress().equals(raw.getLocalAddress()), "getLocalAddress");
        check(tls.getRemoteSocketAddress().equals(raw.getRemoteSocketAddress()), "remote");
        check(tls.getLocalSocketAddress().equals(raw.getLocalSocketAddress()), "local");
    }

    static void options(SSLSocket s) throws Exception {
        for (boolean on : new boolean[] {true, false}) {
            s.setTcpNoDelay(on);
            s.setKeepAlive(on);
            s.setReuseAddress(on);
            System.out.println("set " + on + ": " + s.getTcpNoDelay() + " " + s.getKeepAlive() + " "
                    + s.getReuseAddress());
        }
        s.setSoTimeout(1234);
        print("timeout", () -> s.getSoTimeout());
        s.setSoLinger(true, 5);
        print("linger", () -> s.getSoLinger());
        s.setSoLinger(false, 0);
        print("no linger", () -> s.getSoLinger());
        s.setTrafficClass(0x10);
        print("traffic class", () -> s.getTrafficClass());
        // The system chooses a size near the one asked for, so two requests far apart differ.
        s.setSendBufferSize(8192);
        int small = s.getSendBufferSize();
        s.setSendBufferSize(65536);
        check(s.getSendBufferSize() > small && small > 0, "send buffer");
        s.setReceiveBufferSize(8192);
        small = s.getReceiveBufferSize();
        s.setReceiveBufferSize(65536);
        check(s.getReceiveBufferSize() > small && small > 0, "receive buffer");
        // The documentation's `this`; a JVM's layered socket answers with the caller's.
        Socket same = s.setOption(StandardSocketOptions.SO_KEEPALIVE, true);
        check(!COMPILED || same == s, "setOption");
        print("option", () -> s.getOption(StandardSocketOptions.SO_KEEPALIVE));
        print("option kept", () -> s.getKeepAlive());
        print("supported", () -> s.supportedOptions().contains(StandardSocketOptions.TCP_NODELAY));
        s.setPerformancePreferences(1, 2, 3);
        print("urgent data", () -> nothing(() -> s.sendUrgentData(1)));
        print("urgent inline", () -> nothing(() -> s.setOOBInline(true)));
        ours("false", () -> s.getOOBInline());
    }

    static void modes(SSLSocket s) {
        System.out.println("client mode " + s.getUseClientMode() + ", need " + s.getNeedClientAuth()
                + ", want " + s.getWantClientAuth() + ", creation " + s.getEnableSessionCreation());
    }

    /** Every method that a closed socket refuses. */
    static void closed(String when, SSLSocket s) {
        Step[] steps = {
            () -> s.bind(new InetSocketAddress(loopback, 0)),
            () -> s.connect(new InetSocketAddress(loopback, 1)),
            () -> s.getInputStream(), () -> s.getOutputStream(), () -> s.shutdownInput(),
            () -> s.shutdownOutput(), () -> s.startHandshake(), () -> s.setSoTimeout(1),
            () -> s.getSoTimeout(), () -> s.setSoLinger(true, 1), () -> s.getSoLinger(),
            () -> s.setTcpNoDelay(true), () -> s.getTcpNoDelay(), () -> s.setKeepAlive(true),
            () -> s.getKeepAlive(), () -> s.setReuseAddress(true), () -> s.getReuseAddress(),
            () -> s.setSendBufferSize(1), () -> s.getSendBufferSize(),
            () -> s.setReceiveBufferSize(1), () -> s.getReceiveBufferSize(),
            () -> s.setTrafficClass(1), () -> s.getTrafficClass(),
            () -> s.setOption(StandardSocketOptions.SO_KEEPALIVE, true),
            () -> s.getOption(StandardSocketOptions.SO_KEEPALIVE), () -> s.getOOBInline(),
        };
        StringBuilder said = new StringBuilder(when + ":");
        for (Step step : steps) {
            String result = of(() -> nothing(step));
            said.append(' ').append(result);
            // The JVM answers some of these from what it keeps of a closed socket.
            if (COMPILED) {
                check(result.equals("SocketException"), when + " " + said);
                try {
                    step.run();
                } catch (Exception failed) {
                    check(failed.getMessage().equals("Socket is closed"), when + " " + failed);
                }
            }
        }
        System.out.println(when + ": refused");
    }

    static void unconnected() throws Exception {
        SSLSocket s = (SSLSocket) factory().createSocket();
        state("unconnected", s);
        System.out.println("ends " + s.getInetAddress() + " " + s.getPort() + " " + s.getLocalPort()
                + " " + s.getRemoteSocketAddress() + " " + s.getLocalSocketAddress());
        modes(s);
        options(s);
        print("input", () -> s.getInputStream());
        print("output", () -> s.getOutputStream());
        ours("IllegalArgumentException", () -> nothing(() -> s.connect(null)));
        print("connect negative",
                () -> nothing(() -> s.connect(new InetSocketAddress(loopback, echo), -1)));
        ours("IllegalArgumentException",
                () -> nothing(() -> s.connect(new SocketAddress() {})));
        state("after refusals", s);
        s.bind(new InetSocketAddress(loopback, 0));
        int port = s.getLocalPort();
        check(port > 0 && s.getLocalAddress().equals(loopback), "bound");
        state("bound", s);
        s.close();
        state("closed", s);
        // The port is free again.
        try (ServerSocket again = new ServerSocket()) {
            again.setReuseAddress(true);
            again.bind(new InetSocketAddress(loopback, port));
        }
        closed("never connected", s);
        print("unresolved after close", () -> nothing(
                () -> s.connect(InetSocketAddress.createUnresolved("a_b", 1))));
    }

    // ---- the ways a socket is made ----

    static Socket made(int way, int port) throws IOException {
        return switch (way) {
            case 0 -> factory().createSocket("127.0.0.1", port);
            case 1 -> factory().createSocket("127.0.0.1", port, loopback, 0);
            case 2 -> factory().createSocket(loopback, port);
            case 3 -> factory().createSocket(loopback, port, loopback, 0);
            default -> {
                Socket socket = factory().createSocket();
                socket.connect(new InetSocketAddress(loopback, port));
                yield socket;
            }
        };
    }

    static void creations() throws Exception {
        try (ServerSocket server = listening()) {
            for (int way = 0; way < 5; way++) {
                Socket s = made(way, server.getLocalPort());
                try (Socket peer = server.accept()) {
                    s.close();
                    check(ends(peer, 60_000), "way " + way + " left its connection open");
                }
            }
            for (boolean autoClose : new boolean[] {true, false}) {
                try (Socket raw = new Socket(loopback, server.getLocalPort());
                        Socket peer = server.accept()) {
                    factory().createSocket(raw, "localhost", 65535, autoClose).close();
                    System.out.println("layered " + autoClose + ": caller's socket closed "
                            + raw.isClosed() + ", ended " + ends(peer, autoClose ? 60_000 : 200));
                }
            }
            // A dropped socket that made its transport is closed by the library.
            if (COMPILED) {
                for (int way = 0; way < 5; way++) {
                    made(way, server.getLocalPort());
                    try (Socket peer = server.accept()) {
                        boolean ended = false;
                        for (int i = 0; i < 1200 && !ended; i++) {
                            System.gc();
                            ended = ends(peer, 50);
                        }
                        check(ended, "dropped, way " + way);
                    }
                }
            }
        }
    }

    static void arguments() throws Exception {
        int free;
        try (ServerSocket server = listening()) {
            free = server.getLocalPort();
        }
        print("port -1", () -> factory().createSocket("a_b", -1));
        print("port 65536", () -> factory().createSocket("localhost", 65536));
        print("local port", () -> factory().createSocket("a_b", 80, null, -1));
        // The port is looked at before the name, however the address was made.
        InetAddress odd = InetAddress.getByAddress("\u00e9", loopback.getAddress());
        print("name and port", () -> factory().createSocket("a_b", 65536));
        print("address port", () -> factory().createSocket(odd, -1));
        print("address port, local", () -> factory().createSocket(odd, 65536, loopback, 0));
        print("address local, odd", () -> factory().createSocket(odd, 80, loopback, -1));
        print("address local port", () -> factory().createSocket(loopback, 80, loopback, 65536));
        print("refused", () -> factory().createSocket("127.0.0.1", free));
        print("refused address", () -> factory().createSocket(loopback, free));
        print("no socket", () -> factory().createSocket((Socket) null, "localhost", -1, true));
        try (ServerSocket server = listening();
                Socket raw = new Socket(loopback, server.getLocalPort());
                Socket peer = server.accept()) {
            ours("IllegalArgumentException",
                    () -> factory().createSocket(raw, "localhost", -1, true));
            print("layered unconnected",
                    () -> factory().createSocket(new Socket(), "localhost", 1, true));
            print("server mode, no socket",
                    () -> factory().createSocket((Socket) null, InputStream.nullInputStream(), true));
            raw.close();
            print("layered closed", () -> factory().createSocket(raw, "localhost", 1, true));
        }
        print("plain factory", () -> SocketFactory.getDefault().createSocket().isConnected());
        SocketFactory own = new SocketFactory() {
            @Override public Socket createSocket(String host, int port) {
                return null;
            }
            @Override public Socket createSocket(String host, int port, InetAddress a, int p) {
                return null;
            }
            @Override public Socket createSocket(InetAddress host, int port) {
                return null;
            }
            @Override public Socket createSocket(InetAddress host, int port, InetAddress a, int p) {
                return null;
            }
        };
        print("own factory", () -> own.createSocket());
    }

    /** A program's own SSLSocket connects through the constructors it inherits. */
    static final class Own extends SSLSocket {
        Own(String host, int port) throws IOException { super(host, port); }
        Own(InetAddress address, int port) throws IOException { super(address, port); }
        Own(String host, int port, InetAddress local) throws IOException {
            super(host, port, local, 0);
        }
        Own(InetAddress address, int port, InetAddress local) throws IOException {
            super(address, port, local, 0);
        }
        @Override public String[] getSupportedCipherSuites() { return null; }
        @Override public String[] getEnabledCipherSuites() { return null; }
        @Override public void setEnabledCipherSuites(String[] suites) {}
        @Override public String[] getSupportedProtocols() { return null; }
        @Override public String[] getEnabledProtocols() { return null; }
        @Override public void setEnabledProtocols(String[] protocols) {}
        @Override public SSLSession getSession() { return null; }
        @Override public void addHandshakeCompletedListener(HandshakeCompletedListener l) {}
        @Override public void removeHandshakeCompletedListener(HandshakeCompletedListener l) {}
        @Override public void startHandshake() {}
        @Override public void setUseClientMode(boolean mode) {}
        @Override public boolean getUseClientMode() { return true; }
        @Override public void setNeedClientAuth(boolean need) {}
        @Override public boolean getNeedClientAuth() { return false; }
        @Override public void setWantClientAuth(boolean want) {}
        @Override public boolean getWantClientAuth() { return false; }
        @Override public void setEnableSessionCreation(boolean flag) {}
        @Override public boolean getEnableSessionCreation() { return true; }
    }

    static void own() throws Exception {
        try (ServerSocket server = listening()) {
            int port = server.getLocalPort();
            Action[] made = {
                () -> new Own("127.0.0.1", port), () -> new Own(loopback, port),
                () -> new Own("127.0.0.1", port, loopback), () -> new Own(loopback, port, loopback),
            };
            for (Action way : made) {
                try (Socket s = (Socket) way.run(); Socket peer = server.accept()) {
                    check(s.isConnected() && s.getPort() == port, "own socket");
                }
            }
        }
        say("own sockets connected");
    }

    static void connected() throws Exception {
        try (ServerSocket server = listening()) {
            InetSocketAddress there = new InetSocketAddress(loopback, server.getLocalPort());
            SSLSocket s = (SSLSocket) factory().createSocket();
            s.connect(there);
            try (Socket peer = server.accept()) {
                state("connected", s);
                print("again", () -> nothing(() -> s.connect(there)));
                Object[] said = new Object[1];
                Thread other = new Thread(() -> said[0] = of(() -> nothing(() -> s.connect(there))));
                other.setDaemon(true);
                other.start();
                other.join(60_000);
                System.out.println("again elsewhere: " + said[0]);
                state("after", s);
                s.close();
                check(ends(peer, 60_000), "closed");
            }
        }
        try (Socket raw = new Socket(loopback, echo)) {
            SSLSocket s = (SSLSocket) factory().createSocket(raw, "localhost", echo, false);
            s.startHandshake();
            ends(s, raw);
            modes(s);
            check(s.toString().contains(String.valueOf(echo)), "toString " + s);
            options(s);
            s.close();
            closed("layered, closed", s);
            System.out.println("caller's socket closed: " + raw.isClosed());
        }
        try (SSLSocket s = (SSLSocket) factory().createSocket("localhost", echo)) {
            s.startHandshake();
            s.close();
            closed("own, closed", s);
        }
    }

    // ---- a caller's own transport ----

    /** Passes everything on to a connected socket, and does what a test asks of it. */
    static final class Relay extends Socket {
        final Socket raw;
        boolean connected = true;
        boolean shut;
        boolean nameless;
        boolean empty;
        /** Run once, in place of the next read. */
        Action reading;
        /** Run once, before the next write. */
        Action writing;
        /** Thrown once by the next question whether connected. */
        Throwable asked;
        int delay;
        String preferences = "none";

        Relay(Socket raw) {
            this.raw = raw;
        }

        @SuppressWarnings("unchecked")
        static <T extends Throwable> void raise(Throwable thrown) throws T {
            throw (T) thrown;
        }

        @Override public boolean isConnected() {
            Throwable once = asked;
            asked = null;
            if (once != null) {
                Relay.<RuntimeException>raise(once);
            }
            return connected;
        }
        @Override public boolean isClosed() { return shut || raw.isClosed(); }
        @Override public InetAddress getInetAddress() {
            return nameless ? null : raw.getInetAddress();
        }
        @Override public int getPort() { return raw.getPort(); }
        @Override public int getSoTimeout() throws SocketException { return raw.getSoTimeout(); }
        @Override public void setSoTimeout(int value) throws SocketException {
            raw.setSoTimeout(value);
        }
        @Override public void shutdownInput() throws IOException { raw.shutdownInput(); }
        @Override public void shutdownOutput() throws IOException { raw.shutdownOutput(); }
        @Override public void close() throws IOException { raw.close(); }
        @Override public void setPerformancePreferences(int a, int b, int c) {
            preferences = a + " " + b + " " + c;
        }

        @Override public InputStream getInputStream() throws IOException {
            InputStream input = raw.getInputStream();
            return new InputStream() {
                @Override public int read() throws IOException { return input.read(); }
                @Override public int read(byte[] b, int offset, int length) throws IOException {
                    if (empty) {
                        return 0;
                    }
                    Action once = reading;
                    reading = null;
                    if (once != null) {
                        try {
                            once.run();
                        } catch (IOException | RuntimeException thrown) {
                            throw thrown;
                        } catch (Exception other) {
                            throw new AssertionError(other);
                        }
                    }
                    if (delay != 0) {
                        try {
                            Thread.sleep(delay);
                        } catch (InterruptedException interrupted) {
                            throw new AssertionError(interrupted);
                        }
                    }
                    return input.read(b, offset, length);
                }
            };
        }

        @Override public OutputStream getOutputStream() throws IOException {
            OutputStream output = raw.getOutputStream();
            return new OutputStream() {
                @Override public void write(int value) throws IOException { output.write(value); }
                @Override public void write(byte[] b, int offset, int length) throws IOException {
                    Action once = writing;
                    writing = null;
                    if (once != null) {
                        try {
                            once.run();
                        } catch (IOException | RuntimeException thrown) {
                            throw thrown;
                        } catch (Exception other) {
                            throw new AssertionError(other);
                        }
                    }
                    output.write(b, offset, length);
                }
                @Override public void flush() throws IOException { output.flush(); }
            };
        }
    }

    interface Scene {
        void play(Relay relay, SSLSocket socket) throws Exception;
    }

    /** A TLS socket over a relay to the echo peer. */
    static void over(boolean autoClose, boolean handshake, Scene scene) throws Exception {
        try (Socket raw = new Socket(loopback, echo)) {
            raw.setSoTimeout(60_000);
            Relay relay = new Relay(raw);
            SSLSocket socket =
                    (SSLSocket) factory().createSocket(relay, "localhost", echo, autoClose);
            if (handshake) {
                socket.startHandshake();
            }
            scene.play(relay, socket);
            raw.close();
            // The program may end before a collection releases a socket that nobody closed.
            of(() -> nothing(socket::close));
        }
    }

    static String write(SSLSocket s) {
        return of(() -> nothing(() -> s.getOutputStream().write(1)));
    }

    public static void main(String[] args) throws Exception {
        loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        echo = Integer.parseInt(System.getenv("TLS_ECHO_PORT"));
        unconnected();
        creations();
        arguments();
        own();
        connected();
        System.out.println("surface walked");
    }
}

/** This library's own rules; nothing is compared. */
class TlsSurfaceRules extends TlsSurface {
    /** Server mode, and what the caller's socket says of itself, which is believed. */
    static void layering() throws Exception {
        try (ServerSocket server = listening();
                Socket raw = new Socket(loopback, server.getLocalPort());
                Socket peer = server.accept()) {
            refused(UnsupportedOperationException.class, "server mode",
                    () -> factory().createSocket(raw, InputStream.nullInputStream(), true));
            Relay says = new Relay(raw);
            says.connected = false;
            refused(SocketException.class, "not connected",
                    () -> factory().createSocket(says, "localhost", 1, false));
            says.connected = true;
            says.shut = true;
            refused(SocketException.class, "closed",
                    () -> factory().createSocket(says, "localhost", 1, false));
            says.shut = false;
            says.nameless = true;
            refused(javax.net.ssl.SSLHandshakeException.class, "no identity",
                    () -> factory().createSocket(says, null, 1, false));
        }
    }

    /** What a transport of the caller's can make happen. */
    static void transports() throws Exception {
        over(false, true, (relay, s) -> {
            s.setPerformancePreferences(1, 2, 3);
            check(relay.preferences.equals("1 2 3"), "preferences " + relay.preferences);
        });
        over(false, false, (relay, s) -> {
            relay.empty = true;
            refused(IOException.class, "a read of nothing", () -> nothing(s::startHandshake));
        });
        over(false, true, (relay, s) -> {
            relay.reading = () -> {
                throw new IOException("broken");
            };
            refused(IOException.class, "read", () -> s.getInputStream().read());
            check(!write(s).equals("done"), "a failed read left the connection usable");
        });
        // Once the input is shut, a transport whose input is ours to shut may fail its read.
        for (boolean autoClose : new boolean[] {true, false}) {
            for (boolean checked : new boolean[] {true, false}) {
                over(autoClose, true, (relay, s) -> {
                    InputStream in = s.getInputStream();
                    // Read past the peer's TLS 1.3 session tickets before shutting down input.
                    // On macOS, data arriving after shutdownInput can break the next write.
                    s.getOutputStream().write(42);
                    check(in.read() == 42, "echo before input shutdown");
                    relay.reading = () -> {
                        refused(IOException.class, "no close_notify yet",
                                () -> nothing(s::shutdownInput));
                        if (checked) {
                            throw new IOException("ended");
                        }
                        throw new IllegalStateException("ended");
                    };
                    // The end of input is the end; anything else thrown fails the connection,
                    // as does any failure of a transport that was not ours to shut.
                    String read = of(() -> in.read());
                    String after = write(s);
                    check(read.equals(checked ? "-1" : "IllegalStateException")
                            && after.equals(autoClose && checked ? "done" : "SSLException"),
                            "input shut during a read, " + autoClose + " " + checked + ": read "
                            + read + ", then write " + after);
                });
            }
        }
        over(true, true, (relay, s) -> {
            InputStream in = s.getInputStream();
            relay.reading = () -> {
                refused(IOException.class, "no close_notify yet", () -> nothing(s::shutdownInput));
                s.close();
                throw new IOException("ended");
            };
            refused(IOException.class, "closed during a read", () -> in.read());
        });
        // With a peer that says nothing, a read after the input is shut would wait without end.
        try (ServerSocket silent = listening();
                Socket raw = new Socket(loopback, silent.getLocalPort());
                Socket peer = silent.accept()) {
            raw.setSoTimeout(60_000);
            SSLSocket s = (SSLSocket) factory().createSocket(raw, "localhost", 1, false);
            refused(IOException.class, "no close_notify yet", () -> nothing(s::shutdownInput));
            refused(SocketException.class, "handshake with the input shut",
                    () -> nothing(s::startHandshake));
            of(() -> nothing(s::close));
        }
        // Shut while the handshake waits, the read ends: the handshake says why, not the protocol.
        try (ServerSocket silent = listening();
                Socket raw = new Socket(loopback, silent.getLocalPort());
                Socket peer = silent.accept()) {
            Relay relay = new Relay(raw);
            SSLSocket s = (SSLSocket) factory().createSocket(relay, "localhost", 1, true);
            relay.reading = () -> {
                refused(IOException.class, "no close_notify yet", () -> nothing(s::shutdownInput));
                return null;
            };
            refused(SocketException.class, "input shut while the handshake waits",
                    () -> nothing(s::startHandshake));
            of(() -> nothing(s::close));
        }
        over(false, true, (relay, s) -> {
            relay.asked = new SocketTimeoutException("from isConnected");
            refused(SocketTimeoutException.class, "asked", () -> s.getInputStream());
            check(!write(s).equals("done"), "a transport that failed left the connection usable");
        });
        over(false, true, (relay, s) -> {
            relay.connected = false;
            refused(SocketException.class, "no longer connected", () -> s.getInputStream());
            relay.connected = true;
        });
        // A second close ends a close that waits to write, but not by closing the caller's socket.
        for (boolean autoClose : new boolean[] {true, false}) {
            over(autoClose, true, (relay, s) -> {
                boolean[] closed = new boolean[1];
                relay.writing = () -> {
                    Thread other = new Thread(() -> of(() -> nothing(s::close)));
                    other.start();
                    other.join();
                    closed[0] = relay.raw.isClosed();
                    return null;
                };
                s.close();
                check(closed[0] == autoClose,
                        "closed again while closing, " + autoClose + ": " + closed[0]);
            });
        }
        // Two threads that ask for the session while the handshake runs get the same one.
        over(false, false, (relay, s) -> {
            relay.delay = 100;
            SSLSession[] got = new SSLSession[1];
            Thread other = new Thread(() -> got[0] = s.getSession());
            other.start();
            Thread.sleep(20);
            SSLSession mine = s.getSession();
            other.join();
            check(mine == got[0] && mine.isValid(), "two sessions");
            // The program ends here, before any collection could release a dropped socket.
            s.close();
        });
    }

    public static void main(String[] args) throws Exception {
        if (!COMPILED) {
            return;
        }
        loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        echo = Integer.parseInt(System.getenv("TLS_ECHO_PORT"));
        quiet = true;
        arguments();
        own();
        layering();
        transports();
    }
}
