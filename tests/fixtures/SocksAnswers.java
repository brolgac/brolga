import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Authenticator;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What a socket makes of a proxy's answers by RFC 1928, RFC 1929 and RFC 9112: only a whole and
 * well-formed success opens it, bytes behind that are the program's, everything else closes it, and
 * the connect's time limit holds in each step. The cases run beside each other and print in order.
 */
public class SocksAnswers {
    // Collecting at every allocation makes a connection slow, and several at once slower.
    static final int LIMIT = System.getenv("JRT_GC_STRESS") == null ? 1500 : 6000;

    interface Script {
        void run(InputStream in, OutputStream out) throws Exception;
    }

    static final List<StringBuilder> texts = new ArrayList<>();
    static final List<Thread> threads = new ArrayList<>();

    static ServerSocket serve(Script script) throws IOException {
        ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        Thread accepting = new Thread(() -> {
            try (Socket caller = server.accept()) {
                caller.setTcpNoDelay(true);
                script.run(caller.getInputStream(), caller.getOutputStream());
                // The connection stays open until the program ends.
                Thread.sleep(60_000);
            } catch (Exception ended) {
                // The caller left.
            }
        });
        accepting.setDaemon(true);
        accepting.start();
        return server;
    }

    static byte[] bytes(int... values) {
        byte[] made = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            made[i] = (byte) values[i];
        }
        return made;
    }

    static byte[] join(byte[]... parts) {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            all.writeBytes(part);
        }
        return all.toByteArray();
    }

    static byte[] filled(int value, int count) {
        byte[] made = new byte[count];
        Arrays.fill(made, (byte) value);
        return made;
    }

    static final byte[] FREE = bytes(5, 0);
    static final byte[] LOGIN = bytes(5, 2);
    static final byte[] KNOWN = bytes(1, 0);
    static final byte[] GRANTED = bytes(5, 0, 0, 1, 1, 2, 3, 4, 0, 80);
    static final byte[] HI = bytes('h', 'i');

    static void attempt(String what, Proxy.Type type, Script script) throws IOException {
        attempt(what, type, LIMIT, script);
    }

    static void attempt(String what, Proxy.Type type, int limit, Script script) throws IOException {
        StringBuilder text = new StringBuilder("-- " + what + "\n");
        texts.add(text);
        ServerSocket server = serve(script);
        Runnable body = () -> {
            long start = System.nanoTime();
            Socket socket = new Socket(new Proxy(type,
                    new InetSocketAddress("127.0.0.1", server.getLocalPort())));
            try {
                socket.connect(new InetSocketAddress(
                        InetAddress.getByAddress(bytes(192, 0, 2, 7)), 80), limit);
                socket.setSoTimeout(limit);
                text.append("  open, then ").append(new String(socket.getInputStream().readNBytes(2)));
            } catch (Exception failed) {
                text.append("  ").append(failed.getClass().getSimpleName()).append(": ")
                        .append(failed.getMessage());
            }
            // Twice the limit leaves room for a loaded machine.
            boolean late = System.nanoTime() - start > limit * 2_000_000L;
            text.append(" | connected=").append(socket.isConnected()).append(" closed=")
                    .append(socket.isClosed()).append(late ? " LATE" : "").append('\n');
            try {
                socket.close();
            } catch (IOException failed) {
                text.append("  close: ").append(failed.getMessage()).append('\n');
            }
        };
        threads.add(threads.size() % 2 == 0
                ? Thread.ofVirtual().start(body) : Thread.ofPlatform().start(body));
    }

    /** A proxy that asks for a login where {@code login} is given; a null part is not reached. */
    static void five(String what, byte[] choice, byte[] login, byte[] reply) throws IOException {
        attempt(what, Proxy.Type.SOCKS, (in, out) -> {
            in.readNBytes(4);
            out.write(choice);
            if (login != null) {
                in.readNBytes(5);
                out.write(login);
            }
            if (reply != null) {
                in.readNBytes(10);
                out.write(reply);
            }
        });
    }

    static void head(InputStream in) throws IOException {
        for (int matched = 0; matched < 4;) {
            int next = in.read();
            matched = next == (matched % 2 == 0 ? '\r' : '\n') ? matched + 1 : 0;
        }
    }

    static void tunnel(String answer) throws IOException {
        attempt("tunnel: " + answer.replace("\r", "\\r").replace("\n", "\\n"), Proxy.Type.HTTP,
                (in, out) -> {
                    head(in);
                    out.write(answer.getBytes());
                });
    }

    static void drip(OutputStream out, byte[] bytes, int pause) throws Exception {
        for (byte one : bytes) {
            out.write(one);
            Thread.sleep(pause);
        }
    }

    static void socks() throws IOException {
        five("choice of version 4", bytes(4, 0), null, GRANTED);
        five("choice of version 0", bytes(0, 0), null, GRANTED);
        five("a login of status 255", LOGIN, bytes(1, 255), GRANTED);
        five("half a login status", LOGIN, bytes(1), null);
        five("every answer at once", join(LOGIN, KNOWN, GRANTED, HI), new byte[0], new byte[0]);
        five("reply of version 4", FREE, null, bytes(4, 0, 0, 1, 1, 2, 3, 4, 0, 80));
        five("reply of version 0", FREE, null, bytes(0, 90, 0, 0, 0, 0, 0, 0, 0, 0));
        five("reply code 9", FREE, null, bytes(5, 9, 0, 1, 0, 0, 0, 0, 0, 0));
        five("reply code 255", FREE, null, bytes(5, 255, 0, 1, 0, 0, 0, 0, 0, 0));
        five("address type 0", FREE, null, bytes(5, 0, 0, 0, 1, 2, 3, 4, 0, 80));
        five("address type 131", FREE, null, bytes(5, 0, 0, 131, 1, 2, 3, 4, 0, 80));
        five("a name of 255 bytes", FREE, null,
                join(bytes(5, 0, 0, 3, 255), filled('n', 255), bytes(0, 80), HI));
        five("a name of 128 bytes", FREE, null,
                join(bytes(5, 0, 0, 3, 128), filled('n', 128), bytes(0, 80), HI));
        five("a name of 0 bytes", FREE, null, join(bytes(5, 0, 0, 3, 0, 0, 80), HI));
        five("a name that stops", FREE, null, join(bytes(5, 0, 0, 3, 255), filled('n', 100)));
        five("an IPv6 address", FREE, null, join(bytes(5, 0, 0, 4), filled(1, 18), HI));
        attempt("a slow choice", Proxy.Type.SOCKS, (in, out) -> {
            in.readNBytes(4);
            Thread.sleep(LIMIT * 2 / 3);
            drip(out, FREE, LIMIT * 2 / 3);
        });
        attempt("a slow login", Proxy.Type.SOCKS, (in, out) -> {
            in.readNBytes(4);
            out.write(LOGIN);
            in.readNBytes(5);
            Thread.sleep(LIMIT * 2 / 3);
            drip(out, KNOWN, LIMIT * 2 / 3);
        });
        attempt("a slow name", Proxy.Type.SOCKS, (in, out) -> {
            in.readNBytes(4);
            out.write(FREE);
            in.readNBytes(10);
            drip(out, join(bytes(5, 0, 0, 3, 255), filled('n', 257)), 50);
        });
    }

    static void tunnels() throws IOException {
        tunnel("HTTP/1.1 200 OK\r\n\r\nhi");
        tunnel("HTTP/1.1 200\r\n\r\nhi");
        tunnel("HTTP/1.1 200 OK\nX: y\n\nhi");
        // A length or coding of the answer says nothing about the tunnel (RFC 9110, 9.3.6).
        tunnel("HTTP/1.1 200 OK\r\nContent-Length: 1\r\nTransfer-Encoding: chunked\r\n\r\nhi");
        tunnel("HTTP/1.1 2000 OK\r\n\r\nhi");
        tunnel("HTTP/1.1 201 OK\r\n\r\nhi");
        tunnel("HTTP/1.1 100 Go\r\n\r\nHTTP/1.1 200 OK\r\n\r\nhi");
        tunnel("HTTP/2 200 OK\r\n\r\nhi");
        tunnel("SSH-2.0-x\r\n\r\nhi");
        tunnel("\r\nHTTP/1.1 200 OK\r\n\r\nhi");
        attempt("tunnel: a slow head", Proxy.Type.HTTP, (in, out) -> {
            head(in);
            drip(out, ("HTTP/1.1 200 OK\r\nX: " + "y".repeat(200) + "\r\n\r\n").getBytes(), 50);
        });
        attempt("tunnel: half a head", Proxy.Type.HTTP, (in, out) -> {
            head(in);
            out.write("HTTP/1.1 200 OK\r\nX: ".getBytes());
        });
        attempt("tunnel: a head without end", Proxy.Type.HTTP, 40 * LIMIT, (in, out) -> {
            byte[] field = ("X: " + "y".repeat(1000) + "\r\n").getBytes();
            out.write("HTTP/1.1 200 OK\r\n".getBytes());
            while (true) {
                out.write(field);
            }
        });
    }

    /** What the program itself puts into the tunnel's head stays inside its field. */
    static void ownFields() throws IOException {
        for (String agent : new String[] {"x\r\nInjected: y", "x\ny", "x\u0000y"}) {
            System.setProperty("http.agent", agent);
            refused("http.agent", InetSocketAddress.createUnresolved("name.invalid", 80));
        }
        System.clearProperty("http.agent");
        for (String host : new String[] {"a\r\nX: y", "a b", "a\tb", "a\u0000b", "a\u007fb"}) {
            refused("host", InetSocketAddress.createUnresolved(host, 80));
        }
    }

    static void refused(String what, InetSocketAddress to) throws IOException {
        boolean[] reached = {false};
        ServerSocket server = serve((in, out) -> {
            reached[0] = in.read() >= 0;
            out.write("HTTP/1.1 200 OK\r\n\r\n".getBytes());
        });
        try (Socket socket = new Socket(new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress("127.0.0.1", server.getLocalPort())))) {
            socket.connect(to, LIMIT);
            System.out.println("a control character in " + what + " was sent: " + reached[0]);
        } catch (IOException failed) {
            System.out.println("a control character in " + what + ": " + failed.getMessage());
        }
    }

    /** A list's HTTP proxy is no SOCKS proxy, and no reason to go directly. */
    static void mixedList() throws IOException {
        Proxy down = new Proxy(Proxy.Type.SOCKS,
                new InetSocketAddress("127.0.0.1", refusingPort()));
        ServerSocket target = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                return List.of(down, new Proxy(Proxy.Type.HTTP, target.getLocalSocketAddress()));
            }

            @Override
            public void connectFailed(URI uri, SocketAddress proxy, IOException failed) {}
        });
        try (Socket socket = new Socket()) {
            socket.connect(target.getLocalSocketAddress(), LIMIT);
            System.out.println("connected past the list");
        } catch (IOException failed) {
            System.out.println("only an HTTP proxy left: " + failed.getMessage());
        }
    }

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
        Authenticator.setDefault(new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication("u", new char[] {'p'});
            }
        });
        // Small enough that a slow build reads past it well within the time limit.
        System.setProperty("jdk.http.maxHeaderSize", "8000");
        socks();
        tunnels();
        for (Thread thread : threads) {
            thread.join();
        }
        texts.forEach(System.out::print);
        ownFields();
        mixedList();
        System.exit(0);
    }
}
