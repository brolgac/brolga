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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Sockets and URL connections through SOCKS proxies of versions 5 and 4 and through HTTP tunnels,
 * against proxies on loopback that say what they were sent.
 */
public class SocksProxies {
    static final List<String> log = new ArrayList<>();

    /** The echoing server's port, which is another in each run. */
    static int origin;

    static synchronized void note(String line) {
        log.add(line);
    }

    static synchronized void dump() {
        log.forEach(System.out::println);
        log.clear();
    }

    interface Script {
        void run(Socket caller, InputStream in, OutputStream out) throws Exception;
    }

    /** A proxy that does the same with every caller. */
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
                        script.run(caller, caller.getInputStream(), caller.getOutputStream());
                    } catch (Exception ended) {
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

    static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder();
        for (byte one : bytes) {
            text.append(' ').append(Integer.toHexString(one & 0xff));
        }
        return text.toString();
    }

    static byte[] bytes(int... values) {
        byte[] made = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            made[i] = (byte) values[i];
        }
        return made;
    }

    static byte[] exactly(InputStream in, int count) throws IOException {
        byte[] read = in.readNBytes(count);
        if (read.length < count) {
            throw new IOException("the caller left");
        }
        return read;
    }

    static byte[] greeting(InputStream in) throws IOException {
        byte[] head = exactly(in, 2);
        byte[] methods = exactly(in, head[1] & 0xff);
        note("  greeting" + hex(head) + hex(methods));
        return methods;
    }

    static void login(InputStream in) throws IOException {
        int version = exactly(in, 1)[0];
        byte[] user = exactly(in, exactly(in, 1)[0] & 0xff);
        byte[] word = exactly(in, exactly(in, 1)[0] & 0xff);
        note("  login " + version + " user" + shortened(user) + " password" + shortened(word));
    }

    static String shortened(byte[] value) {
        return value.length > 20 ? " of " + value.length + " bytes" : " [" + hex(value) + " ]";
    }

    static void request(InputStream in) throws IOException {
        byte[] head = exactly(in, 4);
        int length = head[3] == 1 ? 4 : head[3] == 4 ? 16 : exactly(in, 1)[0] & 0xff;
        byte[] target = exactly(in, length);
        byte[] port = exactly(in, 2);
        boolean echoing = ((port[0] & 0xff) << 8 | port[1] & 0xff) == origin;
        note("  request" + hex(head) + shortened(target)
                + (echoing ? " port of the origin" : " port" + hex(port)));
    }

    static final byte[] NO_LOGIN = bytes(5, 0);
    static final byte[] GRANTED = bytes(5, 0, 0, 1, 10, 1, 2, 3, 0x12, 0x34);

    /** Version 5 without a login: {@code reply} ends the exchange, then the proxy echoes. */
    static Script five(byte[] choice, byte[] reply) {
        return (caller, in, out) -> {
            greeting(in);
            out.write(choice);
            if (choice.length != 2 || choice[0] != 5 || choice[1] != 0) {
                return;
            }
            request(in);
            out.write(reply);
            echo(in, out);
        };
    }

    static Script withLogin(int status) {
        return (caller, in, out) -> {
            greeting(in);
            out.write(bytes(5, 2));
            login(in);
            out.write(bytes(1, status));
            if (status != 0) {
                return;
            }
            request(in);
            out.write(GRANTED);
            echo(in, out);
        };
    }

    static Script four(byte[] reply) {
        return (caller, in, out) -> {
            byte[] head = exactly(in, 8);
            StringBuilder user = new StringBuilder();
            for (int next; (next = in.read()) > 0;) {
                user.append((char) next);
            }
            note("  version 4" + hex(head) + " user id is the user's name: "
                    + user.toString().equals(System.getProperty("user.name")));
            out.write(reply);
            if (reply.length == 8) {
                echo(in, out);
            }
        };
    }

    static void echo(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[256];
        for (int count; (count = in.read(buffer)) >= 0;) {
            out.write(buffer, 0, count);
        }
    }

    static Proxy socks(ServerSocket server) {
        return new Proxy(Proxy.Type.SOCKS,
                new InetSocketAddress(server.getInetAddress(), server.getLocalPort()));
    }

    static Proxy socks(Script script) throws IOException {
        return socks(serve(script));
    }

    static Proxy tunnel(ServerSocket server) {
        return new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress(server.getInetAddress(), server.getLocalPort()));
    }

    static String describe(Socket socket) {
        String text = "inet=" + socket.getInetAddress() + " port=" + socket.getPort()
                + " remote=" + socket.getRemoteSocketAddress()
                + " local=" + socket.getLocalAddress() + " connected=" + socket.isConnected()
                + " bound=" + socket.isBound() + " closed=" + socket.isClosed()
                + " " + socket.toString().replaceAll("localport=\\d+", "localport=N");
        return text.replace("=" + origin, "=ORIGIN").replace(":" + origin, ":ORIGIN");
    }

    static String failure(Throwable failed) {
        Throwable cause = failed.getCause();
        return failed.getClass().getName() + ": " + failed.getMessage()
                + (cause == null ? "" : " (cause " + cause.getClass().getSimpleName() + ")");
    }

    /** Connects, says how that went, and sends a line there and back. */
    static void attempt(String what, Socket socket, SocketAddress to, int timeout) {
        System.out.println("-- " + what);
        try (socket) {
            try {
                socket.connect(to, timeout);
                socket.getOutputStream().write('!');
                System.out.println("  echoed " + (char) socket.getInputStream().read());
                System.out.println("  " + describe(socket));
            } catch (Exception failed) {
                System.out.println("  " + failure(failed) + " | " + describe(socket));
            }
        } catch (IOException failed) {
            System.out.println("  close " + failure(failed));
        }
        dump();
    }

    static InetSocketAddress at(String literal, int port) throws IOException {
        return new InetSocketAddress(InetAddress.getByName(literal), port);
    }

    static InetSocketAddress far() throws IOException {
        return at("192.0.2.7", 80);
    }

    static InetSocketAddress named(String name, int port) {
        return InetSocketAddress.createUnresolved(name, port);
    }

    static void constructors() {
        System.out.println("== constructors");
        Proxy[] given = {null, Proxy.NO_PROXY, new Proxy(Proxy.Type.SOCKS, named("p.invalid", 1)),
                new Proxy(Proxy.Type.HTTP, named("p.invalid", 1))};
        for (Proxy proxy : given) {
            try (Socket made = new Socket(proxy)) {
                System.out.println(describe(made));
            } catch (Exception failed) {
                System.out.println(failure(failed));
            }
        }
        try {
            new Socket(new Proxy(null, named("p.invalid", 1)));
        } catch (Exception failed) {
            System.out.println(failure(failed));
        }
    }

    static void targets() throws Exception {
        System.out.println("== targets");
        Proxy proxy = socks(five(NO_LOGIN, GRANTED));
        attempt("IPv4", new Socket(proxy), far(), 5000);
        attempt("no time limit", new Socket(proxy), far(), 0);
        attempt("IPv6", new Socket(proxy), at("2001:db8::5", 80), 5000);
        attempt("unresolved", new Socket(proxy), named("only.proxy.invalid", 81), 5000);
        attempt("a named address", new Socket(proxy), new InetSocketAddress(
                InetAddress.getByAddress("given.example", bytes(10, 1, 1, 1)), 82), 5000);
        attempt("loopback", new Socket(proxy), at("127.0.0.1", 9), 5000);
        attempt("wildcard", new Socket(proxy), at("0.0.0.0", 9), 5000);
        attempt("port 0", new Socket(proxy), at("192.0.2.1", 0), 5000);
        attempt("unresolved loopback", new Socket(proxy), named("localhost", 9), 5000);
        attempt("Latin-1 and beyond", new Socket(proxy), named("\u00e9\u20ac.invalid", 1), 5000);
        attempt("255 bytes of name", new Socket(proxy), named("a".repeat(255), 1), 5000);
        attempt("256 bytes of name", new Socket(proxy), named("a".repeat(256), 1), 5000);
        attempt("proxy by name", new Socket(new Proxy(Proxy.Type.SOCKS,
                named("localhost", ((InetSocketAddress) proxy.address()).getPort()))), far(), 5000);
        Socket bound = new Socket(proxy);
        bound.bind(at("127.0.0.1", 0));
        int local = bound.getLocalPort();
        bound.connect(far(), 5000);
        System.out.println("-- bound first: same port " + (bound.getLocalPort() == local));
        bound.close();
        dump();
    }

    static void replies() throws Exception {
        System.out.println("== replies");
        for (int code = 1; code <= 8; code++) {
            attempt("reply " + code, new Socket(socks(five(NO_LOGIN,
                    bytes(5, code, 0, 1, 0, 0, 0, 0, 0, 0)))), far(), 5000);
        }
        attempt("no acceptable method",
                new Socket(socks(five(bytes(5, 0xff), GRANTED))), far(), 5000);
        attempt("a method not offered",
                new Socket(socks(five(bytes(5, 1), GRANTED))), far(), 5000);
        for (int type : new int[] {2, 5}) {
            attempt("address type " + type, new Socket(socks(five(NO_LOGIN,
                    bytes(5, 0, 0, type, 0, 0, 0, 0, 0, 0)))), far(), 5000);
        }
        attempt("a name in the reply", new Socket(socks(five(NO_LOGIN,
                bytes(5, 0, 0, 3, 3, 'a', 'b', 'c', 0, 80)))), far(), 5000);
        byte[] six = new byte[22];
        System.arraycopy(bytes(5, 0, 0, 4), 0, six, 0, 4);
        attempt("an IPv6 address in the reply",
                new Socket(socks(five(NO_LOGIN, six))), far(), 5000);
    }

    /** The proxy sends the first {@code count} bytes of its answers and ends its stream. */
    static Script cut(int count) {
        return (caller, in, out) -> {
            greeting(in);
            out.write(NO_LOGIN, 0, Math.min(count, 2));
            if (count >= 2) {
                request(in);
                out.write(GRANTED, 0, count - 2);
            }
            caller.shutdownOutput();
            in.read();
        };
    }

    static void broken() throws Exception {
        System.out.println("== ends, stalls and pieces");
        for (int count : new int[] {0, 1, 2, 5, 11}) {
            attempt("ends after " + count + " bytes",
                    new Socket(socks(cut(count))), far(), 5000);
        }
        for (int count : new int[] {0, 1, 2, 5, 11}) {
            Script stalls = (caller, in, out) -> {
                greeting(in);
                out.write(NO_LOGIN, 0, Math.min(count, 2));
                if (count >= 2) {
                    request(in);
                    out.write(GRANTED, 0, count - 2);
                }
                in.read();
            };
            attempt("stalls after " + count + " bytes", new Socket(socks(stalls)), far(), 500);
        }
        // Neither pause alone passes the limit, and both do.
        Script slow = (caller, in, out) -> {
            greeting(in);
            Thread.sleep(3000);
            out.write(NO_LOGIN);
            request(in);
            Thread.sleep(3000);
            out.write(GRANTED);
            in.read();
        };
        attempt("one limit for the exchange", new Socket(socks(slow)), far(), 4500);
        Script late = (caller, in, out) -> {
            greeting(in);
            Thread.sleep(2000);
            out.write(NO_LOGIN);
            request(in);
            out.write(GRANTED);
            echo(in, out);
        };
        Socket patient = new Socket(socks(late));
        patient.setSoTimeout(300);
        attempt("the read limit is not the connect's", patient, far(), 0);
        Script pieces = (caller, in, out) -> {
            caller.setTcpNoDelay(true);
            greeting(in);
            for (byte one : NO_LOGIN) {
                out.write(one);
                Thread.sleep(20);
            }
            request(in);
            for (byte one : GRANTED) {
                out.write(one);
                Thread.sleep(20);
            }
            echo(in, out);
        };
        attempt("single bytes", new Socket(socks(pieces)), far(), 5000);
        byte[] behind = Arrays.copyOf(GRANTED, GRANTED.length + 2);
        behind[GRANTED.length] = 'h';
        behind[GRANTED.length + 1] = 'i';
        attempt("bytes behind the answer", new Socket(socks(five(NO_LOGIN, behind))), far(), 5000);
    }

    static void asking(String user, char[] password) {
        Authenticator.setDefault(new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                note("  asked " + getRequestingHost() + " " + getRequestingSite() + " "
                        + getRequestingProtocol() + " \"" + getRequestingPrompt() + "\" "
                        + getRequestingScheme() + " " + getRequestingURL() + " "
                        + getRequestorType());
                return new PasswordAuthentication(user, password);
            }
        });
    }

    static void logins() throws Exception {
        System.out.println("== logins");
        String[][] logins = {{"bob", "pw"}, {"", ""}, {"bob", ""}, {"\u00e9\u20ac", "\u00fc\u20ac"},
                {"u".repeat(255), "p".repeat(255)}, {"u".repeat(256), "p"}, {"u", "p".repeat(256)}};
        for (String[] login : logins) {
            char[] password = login[1].toCharArray();
            asking(login[0], password);
            attempt("login of " + login[0].length() + " and " + login[1].length(),
                    new Socket(socks(withLogin(0))), far(), 5000);
            System.out.println("  the program's password is left as it was: "
                    + new String(password).equals(login[1]));
        }
        asking("bob", "secret".toCharArray());
        attempt("refused", new Socket(socks(withLogin(1))), far(), 5000);
        attempt("not wanted", new Socket(socks(five(NO_LOGIN, GRANTED))), far(), 5000);
        Authenticator.setDefault(new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                throw new IllegalStateException("no login today");
            }
        });
        attempt("the authenticator throws", new Socket(socks(withLogin(0))), far(), 5000);
        Authenticator.setDefault(null);
    }

    static void versionFour() throws Exception {
        System.out.println("== version 4");
        System.setProperty("socksProxyVersion", "4");
        byte[] granted = bytes(0, 90, 0, 0, 0, 0, 0, 0);
        Proxy proxy = socks(four(granted));
        attempt("IPv4", new Socket(proxy), far(), 5000);
        attempt("a named address", new Socket(proxy), new InetSocketAddress(
                InetAddress.getByAddress("given.example", bytes(10, 1, 1, 1)), 82), 5000);
        attempt("unresolved", new Socket(proxy), named("only.proxy.invalid", 81), 5000);
        attempt("IPv6", new Socket(proxy), at("2001:db8::5", 80), 5000);
        for (int code : new int[] {91, 92, 93, 1}) {
            attempt("reply " + code, new Socket(socks(four(bytes(0, code, 0, 0, 0, 0, 0, 0)))),
                    far(), 5000);
        }
        Script ends = (caller, in, out) -> {
            exactly(in, 9);
            out.write(bytes(0, 90, 0));
            caller.shutdownOutput();
            echo(in, OutputStream.nullOutputStream());
        };
        attempt("ends early", new Socket(socks(ends)), far(), 5000);
        attempt("stalls", new Socket(socks(four(bytes(0, 90)))), far(), 500);
        System.setProperty("socksProxyVersion", "something else");
        attempt("any other value is 5", new Socket(socks(five(NO_LOGIN, GRANTED))), far(), 5000);
        System.clearProperty("socksProxyVersion");
    }

    static void properties() throws Exception {
        System.out.println("== properties");
        ServerSocket proxy = serve(five(NO_LOGIN, GRANTED));
        System.setProperty("socksProxyPort", "" + proxy.getLocalPort());
        System.setProperty("socksProxyHost", "127.0.0.1");
        attempt("far", new Socket(), far(), 5000);
        attempt("unresolved", new Socket(), named("only.proxy.invalid", 81), 5000);
        attempt("loopback stays direct", new Socket(), at("127.0.0.1", origin), 5000);
        attempt("unresolved loopback stays direct", new Socket(), named("localhost", origin), 5000);
        attempt("IPv6 loopback in full", new Socket(), at("::1", 9), 5000);
        attempt("NO_PROXY", new Socket(Proxy.NO_PROXY), at("127.0.0.1", origin), 5000);
        try (Socket made = new Socket("only.proxy.invalid", 7)) {
            System.out.println("-- constructor by name: " + made.getInetAddress() + " " + made.getPort());
        }
        dump();
        System.setProperty("socksNonProxyHosts", "*.direct.invalid|192.0.2.1*");
        attempt("a listed name", new Socket(), named("a.DIRECT.invalid", 1), 5000);
        attempt("loopback beside a list", new Socket(), at("127.0.0.1", origin), 5000);
        attempt("another address", new Socket(), at("192.0.2.9", 80), 5000);
        System.setProperty("socksNonProxyHosts", "");
        attempt("loopback beside an empty list", new Socket(), at("127.0.0.1", origin), 5000);
        System.clearProperty("socksNonProxyHosts");
        System.setProperty("socksProxyHost", "p.invalid");
        attempt("a proxy with no address", new Socket(), far(), 5000);
        System.setProperty("socksProxyHost", "127.0.0.1");
        int free;
        try (ServerSocket closed = new ServerSocket(0)) {
            free = closed.getLocalPort();
        }
        System.setProperty("socksProxyPort", "" + free);
        attempt("no proxy listens", new Socket(), far(), 5000);
        attempt("no proxy listens, given", new Socket(new Proxy(Proxy.Type.SOCKS,
                at("127.0.0.1", free))), far(), 0);
        System.clearProperty("socksProxyHost");
        System.clearProperty("socksProxyPort");
    }

    static void selecting(List<Proxy> answer) {
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                note("  select " + uri.toString().replaceAll("(localhost|127.0.0.1):\\d+", "$1:N"));
                return answer;
            }

            @Override
            public void connectFailed(URI uri, SocketAddress proxy, IOException failed) {
                note("  connectFailed "
                        + uri.toString().replaceAll("(localhost|127.0.0.1):\\d+", "$1:N") + " "
                        + proxy.toString().replaceAll(":\\d+$", ":N") + " " + failure(failed));
            }
        });
    }

    static void selectors() throws Exception {
        System.out.println("== selectors");
        ProxySelector standard = ProxySelector.getDefault();
        Proxy good = socks(five(NO_LOGIN, GRANTED));
        InetSocketAddress here = at("127.0.0.1", origin);
        selecting(List.of(good));
        attempt("far", new Socket(), far(), 5000);
        attempt("loopback goes where the selector says", new Socket(), here, 5000);
        attempt("IPv6", new Socket(), at("2001:db8::5", 80), 5000);
        attempt("unresolved", new Socket(), named("only.proxy.invalid", 81), 5000);
        attempt("NO_PROXY asks nobody", new Socket(Proxy.NO_PROXY), here, 5000);
        attempt("a proxy of its own asks nobody", new Socket(good), far(), 5000);
        selecting(List.of());
        attempt("an empty list", new Socket(), here, 5000);
        selecting(List.of(Proxy.NO_PROXY, good));
        attempt("direct first", new Socket(), here, 5000);
        selecting(List.of(new Proxy(Proxy.Type.HTTP, named("p.invalid", 1)), good));
        attempt("HTTP first", new Socket(), here, 5000);
        selecting(List.of(socks(five(NO_LOGIN, bytes(5, 5, 0, 1, 0, 0, 0, 0, 0, 0))), good));
        attempt("a proxy that answers has decided", new Socket(), far(), 5000);
        int free;
        try (ServerSocket closed = new ServerSocket(0)) {
            free = closed.getLocalPort();
        }
        selecting(List.of(new Proxy(Proxy.Type.SOCKS, named("127.0.0.1", free))));
        attempt("no proxy listens", new Socket(), far(), 5000);
        selecting(List.of(new Proxy(Proxy.Type.SOCKS, named("p.invalid", 1))));
        attempt("a proxy with no address", new Socket(), far(), 5000);
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                throw new IllegalStateException("no answer");
            }

            @Override
            public void connectFailed(URI uri, SocketAddress proxy, IOException failed) {}
        });
        attempt("select throws", new Socket(), far(), 5000);
        ProxySelector.setDefault(null);
        attempt("no selector", new Socket(), here, 5000);
        ProxySelector.setDefault(standard);
    }

    static void ending() throws Exception {
        System.out.println("== close and interrupt");
        for (String kind : new String[] {"close", "interrupt a virtual thread",
                "interrupt a platform thread"}) {
            Script silent = (caller, in, out) -> {
                greeting(in);
                in.read();
            };
            Socket socket = new Socket(socks(silent));
            InetSocketAddress to = far();
            Runnable connecting = () -> {
                try {
                    socket.connect(to, 4000);
                } catch (Exception failed) {
                    note("  " + failure(failed) + " interrupted="
                            + Thread.currentThread().isInterrupted() + " closed=" + socket.isClosed());
                }
            };
            Thread thread = (kind.contains("virtual") ? Thread.ofVirtual() : Thread.ofPlatform())
                    .unstarted(connecting);
            thread.start();
            Thread.sleep(500);
            if (kind.equals("close")) {
                socket.close();
            } else {
                thread.interrupt();
            }
            thread.join();
            System.out.println("-- " + kind);
            dump();
        }
        Socket twice = new Socket(socks(five(NO_LOGIN, bytes(5, 5, 0, 1, 0, 0, 0, 0, 0, 0))));
        attempt("refused", twice, far(), 5000);
        attempt("again", twice, far(), 5000);
    }

    /** An HTTP proxy that says {@code head} to a {@code CONNECT}, and then answers each byte. */
    static Script connect(String head) {
        return (caller, in, out) -> {
            StringBuilder request = new StringBuilder();
            while (!request.toString().endsWith("\r\n\r\n")) {
                request.append((char) exactly(in, 1)[0]);
            }
            note("  " + request.toString().trim()
                    .replaceAll("Java/\\S+", "Java/N").replace("\r\n", " | "));
            out.write(head.getBytes(StandardCharsets.ISO_8859_1));
            if (head.isEmpty()) {
                return;
            }
            echo(in, out);
        };
    }

    static void tunnelled(String what, ServerSocket proxy, InetSocketAddress to) {
        Socket socket = new Socket(tunnel(proxy));
        System.out.println("-- " + what);
        try (socket) {
            socket.connect(to, 5000);
            socket.getOutputStream().write('!');
            System.out.println("  echoed " + (char) socket.getInputStream().read());
            // The socket names the proxy as its peer.
            System.out.println("  peer is the proxy: "
                    + (socket.getPort() == proxy.getLocalPort()
                            && socket.getInetAddress().equals(proxy.getInetAddress())));
        } catch (Exception failed) {
            System.out.println("  " + failure(failed) + " closed=" + socket.isClosed());
        }
        dump();
    }

    static void tunnels() throws Exception {
        System.out.println("== HTTP tunnels");
        ServerSocket proxy = serve(connect("HTTP/1.1 200 OK\r\n\r\n"));
        tunnelled("IPv4", proxy, far());
        tunnelled("another port", proxy, at("192.0.2.7", 8443));
        tunnelled("IPv6", proxy, at("2001:db8::5", 443));
        tunnelled("a named address", proxy, new InetSocketAddress(
                InetAddress.getByAddress("given.example", bytes(10, 1, 1, 1)), 82));
        tunnelled("unresolved", proxy, named("only.proxy.invalid", 443));
        tunnelled("loopback", proxy, at("127.0.0.1", 9));
        for (String head : new String[] {
                "HTTP/1.0 200 Connection established\r\nVia: x\r\n\r\n",
                "HTTP/1.1 204 No Content\r\n\r\n",
                "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n",
                "HTTP/1.1 407 Who\r\nProxy-Authenticate: Basic realm=\"r\"\r\n\r\n"}) {
            tunnelled(head.substring(0, head.indexOf('\r')), serve(connect(head)), far());
        }
        tunnelled("the proxy ends", serve(connect("")), far());
        int free;
        try (ServerSocket closed = new ServerSocket(0)) {
            free = closed.getLocalPort();
        }
        attempt("no proxy listens",
                new Socket(new Proxy(Proxy.Type.HTTP, at("127.0.0.1", free))), far(), 5000);
        attempt("a proxy with no address",
                new Socket(new Proxy(Proxy.Type.HTTP, named("p.invalid", 1))), far(), 5000);
    }

    /** A SOCKS proxy that answers the HTTP request behind it itself. */
    static Script web() {
        return (caller, in, out) -> {
            greeting(in);
            out.write(NO_LOGIN);
            request(in);
            out.write(GRANTED);
            StringBuilder head = new StringBuilder();
            while (!head.toString().endsWith("\r\n\r\n")) {
                head.append((char) exactly(in, 1)[0]);
            }
            note("  " + head.substring(0, head.indexOf("\r\n")));
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nhi"
                    .getBytes(StandardCharsets.ISO_8859_1));
            in.read();
        };
    }

    static void fetch(String url, Proxy proxy) {
        System.out.println("-- " + url.replaceAll("127.0.0.1:\\d+", "127.0.0.1:N"));
        try {
            URI uri = new URI(url);
            HttpURLConnection connection = (HttpURLConnection) (proxy == null
                    ? uri.toURL().openConnection() : uri.toURL().openConnection(proxy));
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            System.out.println("  " + connection.getResponseCode() + " "
                    + new String(connection.getInputStream().readAllBytes())
                    + " usingProxy=" + connection.usingProxy());
        } catch (Exception failed) {
            System.out.println("  " + failure(failed));
        }
        dump();
    }

    static void urls() throws Exception {
        System.out.println("== URL connections");
        ServerSocket proxy = serve(web());
        fetch("http://only.proxy.invalid:8/x", socks(proxy));
        fetch("http://192.0.2.7/y", socks(proxy));
        System.setProperty("socksProxyPort", "" + proxy.getLocalPort());
        System.setProperty("socksProxyHost", "127.0.0.1");
        fetch("http://only.proxy.invalid/z", null);
        System.clearProperty("socksProxyHost");
        System.clearProperty("socksProxyPort");
    }

    /** A web server on loopback, for the entry of a list that is no proxy. */
    static Script page() {
        return (caller, in, out) -> {
            StringBuilder head = new StringBuilder();
            while (!head.toString().endsWith("\r\n\r\n")) {
                head.append((char) exactly(in, 1)[0]);
            }
            note("  directly " + head.substring(0, head.indexOf("\r\n")));
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nhi"
                    .getBytes(StandardCharsets.ISO_8859_1));
            in.read();
        };
    }

    /** A URL connection goes on past a proxy that refuses, and reports it. */
    static void urlRefusals() throws Exception {
        System.out.println("== URL connections and proxies that fail");
        ServerSocket direct = serve(page());
        String url = "http://192.0.2.7/r";
        Proxy refusing = socks(five(NO_LOGIN, bytes(5, 5, 0, 1, 0, 0, 0, 0, 0, 0)));
        Proxy unwilling = socks(five(bytes(5, 0xff), GRANTED));
        Proxy good = socks(web());
        int free;
        try (ServerSocket closed = new ServerSocket(0)) {
            free = closed.getLocalPort();
        }
        Proxy down = new Proxy(Proxy.Type.SOCKS, named("127.0.0.1", free));
        Proxy unknown = new Proxy(Proxy.Type.SOCKS, named("p.invalid", 1));
        for (Proxy given : new Proxy[] {refusing, unwilling, down, unknown}) {
            fetch(url, given);
        }
        ProxySelector standard = ProxySelector.getDefault();
        for (Proxy first : new Proxy[] {refusing, unwilling, down, unknown}) {
            selecting(List.of(first, good));
            fetch(url, null);
        }
        // The last to be fetched: its port is the one that goes unprinted.
        origin = direct.getLocalPort();
        selecting(List.of(refusing, Proxy.NO_PROXY));
        fetch("http://127.0.0.1:" + direct.getLocalPort() + "/r", null);
        ProxySelector.setDefault(standard);
    }

    public static void main(String[] args) throws Exception {
        ServerSocket echoing = serve((caller, in, out) -> echo(in, out));
        origin = echoing.getLocalPort();
        constructors();
        targets();
        replies();
        broken();
        logins();
        versionFour();
        properties();
        selectors();
        ending();
        tunnels();
        urls();
        urlRefusals();
    }
}
