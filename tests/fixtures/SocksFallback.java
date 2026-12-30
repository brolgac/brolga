import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.util.List;

/**
 * A selector's list whose first proxies cannot be reached: the socket goes on to the next entry
 * with what the program set and bound before it connected, under the one time limit.
 */
public class SocksFallback {
    /** The port of the last caller of the proxy or the server. */
    static volatile int caller;

    static int failures;

    interface Peer {
        void answer(InputStream in, OutputStream out) throws IOException;
    }

    static ServerSocket serve(Peer peer) throws IOException {
        ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        Thread accepting = new Thread(() -> {
            while (true) {
                try (Socket made = server.accept()) {
                    caller = made.getPort();
                    peer.answer(made.getInputStream(), made.getOutputStream());
                } catch (IOException ended) {
                    if (server.isClosed()) {
                        return;
                    }
                }
            }
        });
        accepting.setDaemon(true);
        accepting.start();
        return server;
    }

    static void echo(InputStream in, OutputStream out) throws IOException {
        for (int next; (next = in.read()) >= 0;) {
            out.write(next);
        }
    }

    static void socks(InputStream in, OutputStream out) throws IOException {
        in.readNBytes(4);
        out.write(new byte[] {5, 0});
        in.readNBytes(10);
        out.write(new byte[] {5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
        echo(in, out);
    }

    static void selecting(int pause, Proxy... list) {
        failures = 0;
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                return List.of(list);
            }

            @Override
            public void connectFailed(URI uri, SocketAddress proxy, IOException failed) {
                failures++;
                try {
                    Thread.sleep(pause);
                } catch (InterruptedException ended) {
                    throw new IllegalStateException(ended);
                }
            }
        });
    }

    static String options(Socket socket) throws IOException {
        return "keepAlive=" + socket.getKeepAlive() + " noDelay=" + socket.getTcpNoDelay()
                + " linger=" + socket.getSoLinger() + " reuse=" + socket.getReuseAddress()
                + " oob=" + socket.getOOBInline() + " class=" + socket.getTrafficClass()
                // The nearest 4 KiB, because macOS sizes them by the segments of the connection.
                + " send=" + (socket.getSendBufferSize() + 2048) / 4096
                + " receive=" + (socket.getReceiveBufferSize() + 2048) / 4096
                + " timeout=" + socket.getSoTimeout();
    }

    static void setOptions(Socket socket) throws IOException {
        socket.setKeepAlive(true);
        socket.setTcpNoDelay(true);
        socket.setSoLinger(true, 3);
        socket.setReuseAddress(true);
        socket.setOOBInline(true);
        socket.setTrafficClass(16);
        socket.setSendBufferSize(20000);
        socket.setReceiveBufferSize(30000);
        socket.setSoTimeout(4000);
    }

    /** The same options after a connect without proxies: macOS enlarges the buffers in one. */
    static String connectedDirectly(InetSocketAddress to) throws IOException {
        try (Socket socket = new Socket(Proxy.NO_PROXY)) {
            setOptions(socket);
            socket.connect(to);
            return options(socket);
        }
    }

    static void attempt(String what, boolean bind, InetSocketAddress to, int timeout) {
        System.out.println("-- " + what);
        try (Socket socket = new Socket()) {
            setOptions(socket);
            if (bind) {
                socket.bind(new InetSocketAddress("127.0.0.1", 0));
            }
            int port = socket.getLocalPort();
            caller = 0;
            socket.connect(to, timeout);
            socket.getOutputStream().write('!');
            System.out.println("  echoed " + (char) socket.getInputStream().read());
            System.out.println("  options kept: " + options(socket).equals(direct));
            if (bind) {
                System.out.println("  port kept: " + (socket.getLocalPort() == port)
                        + ", seen by the peer: " + (caller == port)
                        + ", address " + socket.getLocalAddress());
            }
        } catch (Exception failed) {
            System.out.println("  " + failed.getClass().getSimpleName() + ": " + failed.getMessage());
        }
        System.out.println("  proxies reported: " + failures);
    }

    static int open() {
        // Linux and macOS each list a process's descriptors in one of these.
        String[] linux = new File("/proc/self/fd").list();
        return (linux != null ? linux : new File("/dev/fd").list()).length;
    }

    /** Each socket that a dead proxy used up is closed as the next one is opened. */
    static void descriptors(Proxy[] list, InetSocketAddress to) throws IOException {
        selecting(0, list);
        int before = open();
        for (int i = 0; i < 40; i++) {
            try (Socket socket = new Socket()) {
                socket.connect(to, 5000);
            }
        }
        // The peers' ends may take a moment to go.
        System.out.println("-- 80 dead proxies passed over, descriptors kept: "
                + (open() - before < 40 ? "none" : open() - before));
    }

    /** What {@link #options} gives where nothing is lost. */
    static String direct;

    /** The two ends of a connection. */
    static ServerSocket holding;
    static Socket held;

    /**
     * A port that refuses for as long as {@code held} is open, and that no other program can take.
     * One that is bound and never listens does so on Linux, but macOS doesn't answer there.
     * It is bound before it connects. Otherwise the system may also choose it as the port of a
     * socket that connects to it, and that socket is then connected to itself.
     */
    static int refusingPort() throws IOException {
        holding = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        held = new Socket(Proxy.NO_PROXY);
        held.bind(new InetSocketAddress("127.0.0.1", 0));
        held.connect(holding.getLocalSocketAddress());
        return held.getLocalPort();
    }

    public static void main(String[] args) throws Exception {
        ServerSocket origin = serve(SocksFallback::echo);
        ServerSocket proxy = serve(SocksFallback::socks);
        Proxy down = new Proxy(Proxy.Type.SOCKS,
                new InetSocketAddress("127.0.0.1", refusingPort()));
        Proxy good = new Proxy(Proxy.Type.SOCKS,
                new InetSocketAddress("127.0.0.1", proxy.getLocalPort()));
        InetSocketAddress far = new InetSocketAddress(InetAddress.getByName("192.0.2.7"), 80);
        InetSocketAddress near = new InetSocketAddress("127.0.0.1", origin.getLocalPort());
        direct = connectedDirectly(near);

        selecting(0, down, good);
        attempt("the second proxy", true, far, 5000);
        selecting(0, down, good);
        attempt("the second proxy, nothing bound", false, far, 0);
        selecting(0, down, down, good);
        attempt("the third proxy", true, far, 5000);
        selecting(0, down, Proxy.NO_PROXY);
        attempt("directly after a proxy", true, near, 5000);
        selecting(0, down, down);
        attempt("no proxy left", true, far, 5000);
        // The limit has run out by the time the next entry is due.
        selecting(3000, down, good);
        attempt("no time for the next proxy", true, far, 1500);
        selecting(3000, down, Proxy.NO_PROXY);
        attempt("no time to go directly", true, near, 1500);
        descriptors(new Proxy[] {down, down, good}, far);
        System.exit(0);
    }
}
