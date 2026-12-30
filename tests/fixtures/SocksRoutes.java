import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Authenticator;
import java.net.HttpURLConnection;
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
import java.util.List;
import java.util.function.Supplier;

/**
 * What one route may not leave to the next: a login goes to the proxy it was asked for, a socket
 * whose connect ended in the middle is not connected again, and a kept URL connection serves only
 * the route it was made through. Each peer names itself in what it notes and answers.
 */
public class SocksRoutes {
    static final List<String> log = new ArrayList<>();

    static synchronized void note(String line) {
        log.add(line);
    }

    static synchronized void dump() {
        log.forEach(System.out::println);
        log.clear();
    }

    interface Script {
        void run(InputStream in, OutputStream out) throws IOException;
    }

    static ServerSocket serve(Script script) throws IOException {
        ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        Thread accepting = new Thread(() -> {
            while (true) {
                Socket caller;
                try {
                    caller = server.accept();
                } catch (IOException ended) {
                    return;
                }
                Thread one = new Thread(() -> {
                    try (caller) {
                        script.run(caller.getInputStream(), caller.getOutputStream());
                    } catch (IOException ended) {
                        // The caller left.
                    }
                });
                one.setDaemon(true);
                one.start();
            }
        });
        accepting.setDaemon(true);
        accepting.start();
        return server;
    }

    static byte[] exactly(InputStream in, int count) throws IOException {
        byte[] read = in.readNBytes(count);
        if (read.length < count) {
            throw new IOException("the caller left");
        }
        return read;
    }

    static void echo(String name, InputStream in, OutputStream out) throws IOException {
        while (in.read() >= 0) {
            note("  " + name + " got data");
            out.write(name.charAt(0));
        }
    }

    /** The proxy's part up to the connection, noting a login and the kind of address. */
    static void open(String name, boolean login, InputStream in, OutputStream out)
            throws IOException {
        exactly(in, 4);
        out.write(new byte[] {5, (byte) (login ? 2 : 0)});
        if (login) {
            exactly(in, 1);
            String user = new String(exactly(in, exactly(in, 1)[0]));
            String word = new String(exactly(in, exactly(in, 1)[0]));
            note("  " + name + " login " + user + "/" + word);
            out.write(new byte[] {1, 0});
        }
        int type = exactly(in, 4)[3];
        exactly(in, (type == 1 ? 4 : type == 4 ? 16 : exactly(in, 1)[0]) + 2);
        note("  " + name + " request with address type " + type);
        out.write(new byte[] {5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
    }

    static ServerSocket proxy(String name) throws IOException {
        return serve((in, out) -> {
            open(name, true, in, out);
            echo(name, in, out);
        });
    }

    /** Answers requests on one connection for as long as they come. */
    static void web(String name, InputStream in, OutputStream out) throws IOException {
        while (true) {
            StringBuilder head = new StringBuilder();
            while (!head.toString().endsWith("\r\n\r\n")) {
                head.append((char) exactly(in, 1)[0]);
            }
            String text = head.toString();
            note("  " + name + " " + text.substring(0, text.indexOf("\r\n"))
                    .replaceAll("127.0.0.1:\\d+", "N")
                    + (text.toLowerCase().contains("proxy-authorization") ? " with its login" : ""));
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 1\r\n\r\nx".getBytes());
        }
    }

    static InetSocketAddress at(ServerSocket server) {
        return new InetSocketAddress("127.0.0.1", server.getLocalPort());
    }

    static Proxy socks(ServerSocket server) {
        return new Proxy(Proxy.Type.SOCKS, at(server));
    }

    static void selecting(Supplier<List<Proxy>> answer, Runnable failed) {
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                return answer.get();
            }

            @Override
            public void connectFailed(URI uri, SocketAddress proxy, IOException why) {
                note("  connectFailed");
                failed.run();
            }
        });
    }

    static void attempt(String what, Socket socket, SocketAddress to, int limit) {
        System.out.println("-- " + what);
        try {
            socket.connect(to, limit);
            socket.getOutputStream().write('!');
            System.out.println("  answer from " + (char) socket.getInputStream().read());
        } catch (IOException failed) {
            System.out.println("  " + failed.getClass().getSimpleName() + ": " + failed.getMessage());
        } catch (RuntimeException failed) {
            System.out.println("  " + failed.getClass().getSimpleName());
        }
        System.out.println("  connected=" + socket.isConnected() + " closed=" + socket.isClosed());
        dump();
    }

    static void end(Socket socket) {
        try {
            socket.close();
        } catch (IOException failed) {
            throw new IllegalStateException(failed);
        }
    }

    /** The first question is answered with an exception, each later one with the proxy's own login. */
    static void throwingOnce(ServerSocket one) {
        boolean[] thrown = {false};
        Authenticator.setDefault(new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                String of = getRequestingPort() == one.getLocalPort() ? "A" : "B";
                note("  asked for " + of);
                if (!thrown[0]) {
                    thrown[0] = true;
                    throw new IllegalStateException();
                }
                return new PasswordAuthentication("user" + of, "pw".toCharArray());
            }
        });
    }

    static void sockets() throws IOException {
        ServerSocket first = proxy("A");
        ServerSocket second = proxy("B");
        ServerSocket origin = serve((in, out) -> echo("D", in, out));
        InetSocketAddress far = new InetSocketAddress(InetAddress.getByName("192.0.2.7"), 80);
        for (int limit : new int[] {0, 5000}) {
            for (Proxy next : new Proxy[] {socks(second), Proxy.NO_PROXY}) {
                throwingOnce(first);
                boolean[] asked = {false};
                selecting(() -> {
                    Proxy chosen = asked[0] ? next : socks(first);
                    asked[0] = true;
                    return List.of(chosen);
                }, () -> {});
                try (Socket socket = new Socket()) {
                    attempt("the login fails with an exception, limit " + limit, socket, far, limit);
                    System.out.println("-- again, " + next.type());
                    // What `connectFailed` is told of a socket in use is not compared.
                    try {
                        socket.connect(next.type() == Proxy.Type.DIRECT ? at(origin) : far, limit);
                        System.out.println("  connected");
                    } catch (IOException failed) {
                        System.out.println("  refused, closed=" + socket.isClosed());
                    }
                }
                synchronized (SocksRoutes.class) {
                    log.removeIf(line -> line.contains("connectFailed"));
                }
                dump();
            }
        }
        // Each proxy gets the login that was asked for it.
        for (ServerSocket proxy : new ServerSocket[] {first, second}) {
            attempt("a login of its own", new Socket(socks(proxy)), far, 5000);
        }

        Authenticator.setDefault(new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(null, new char[0]);
            }
        });
        attempt("a login without a name", new Socket(socks(first)), far, 5000);

        Proxy down = new Proxy(Proxy.Type.SOCKS,
                new InetSocketAddress("127.0.0.1", refusingPort()));
        selecting(() -> null, () -> {});
        attempt("no list", new Socket(), at(origin), 5000);
        Socket early = new Socket();
        selecting(() -> {
            end(early);
            return List.of(Proxy.NO_PROXY);
        }, () -> {});
        attempt("closed by the selector, direct", early, at(origin), 5000);
        Socket late = new Socket();
        selecting(() -> List.of(down, Proxy.NO_PROXY), () -> end(late));
        attempt("closed by connectFailed, direct", late, at(origin), 5000);
        held.close();
        ProxySelector.setDefault(null);
        Authenticator.setDefault(null);
    }

    static void fetch(String url, Proxy proxy) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) (proxy == null
                ? new URI(url).toURL().openConnection()
                : new URI(url).toURL().openConnection(proxy));
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        connection.setRequestProperty("Proxy-Authorization", "Basic c2VjcmV0");
        connection.getInputStream().readAllBytes();
        // How many connections are kept is not compared, only whose they are.
        synchronized (SocksRoutes.class) {
            log.removeIf(line -> line.contains("request with"));
        }
        System.out.println("-- " + (proxy == null ? "selected" : proxy.type()) + " "
                + connection.getResponseCode());
        dump();
    }

    static void urls() throws Exception {
        System.out.println("== kept URL connections");
        Script one = (in, out) -> {
            open("A", false, in, out);
            web("A", in, out);
        };
        Script other = (in, out) -> {
            open("B", false, in, out);
            web("B", in, out);
        };
        Proxy first = socks(serve(one));
        Proxy second = socks(serve(other));
        ServerSocket origin = serve((in, out) -> web("D", in, out));
        ServerSocket web = serve((in, out) -> web("P", in, out));
        String url = "http://127.0.0.1:" + origin.getLocalPort() + "/";
        for (Proxy proxy : new Proxy[] {first, first, second, Proxy.NO_PROXY,
                new Proxy(Proxy.Type.HTTP, at(web)), second}) {
            fetch(url, proxy);
        }
        for (Proxy proxy : new Proxy[] {first, Proxy.NO_PROXY, second}) {
            selecting(() -> List.of(proxy), () -> {});
            fetch(url, null);
        }
        ProxySelector.setDefault(null);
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
        sockets();
        urls();
        System.exit(0);
    }
}
