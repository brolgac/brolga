import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** A request that is sent again by another route carries the head of that route. */
public class UrlHttpResent {
    static final List<String> log = new CopyOnWriteArrayList<>();

    /** A server that records all that arrives, and may ask for a login or end without answering. */
    static final class Peer {
        final String name;
        final boolean login;
        final ServerSocket listener;
        /** Which of the requests that pass the login gets no answer, counted from 1. */
        volatile int silentAt;
        /** Whether the listener ends with the unanswered request. */
        volatile boolean dies;
        private int passed;

        Peer(String name, boolean login) throws IOException {
            this(name, login, "127.0.0.1");
        }

        Peer(String name, boolean login, String address) throws IOException {
            this.name = name;
            this.login = login;
            listener = new ServerSocket(0, 50, InetAddress.getByName(address));
            daemon(() -> {
                try {
                    while (true) {
                        var socket = listener.accept();
                        daemon(() -> serve(socket));
                    }
                } catch (IOException ended) {
                }
            });
        }

        int port() {
            return listener.getLocalPort();
        }

        Proxy proxy() {
            return proxy("127.0.0.1");
        }

        Proxy proxy(String address) {
            return new Proxy(Proxy.Type.HTTP, new InetSocketAddress(address, port()));
        }

        private void serve(Socket socket) {
            try (socket) {
                var in = new BufferedInputStream(socket.getInputStream());
                var out = socket.getOutputStream();
                for (String first; (first = line(in)) != null;) {
                    var seen = new StringBuilder(name + " got " + first);
                    int length = 0;
                    boolean chunked = false;
                    boolean signed = false;
                    for (String field; (field = line(in)) != null && !field.isEmpty();) {
                        seen.append(" | ").append(field);
                        String lower = field.toLowerCase(Locale.ROOT);
                        if (lower.startsWith("content-length:")) {
                            length = Integer.parseInt(lower.substring(15).strip());
                        }
                        chunked |= lower.startsWith("transfer-encoding:");
                        signed |= lower.startsWith("proxy-authorization:");
                    }
                    if (chunked) {
                        seen.append(" BODY ");
                        for (String size; (size = line(in)) != null && !size.equals("0");) {
                            int count = Integer.parseInt(size, 16);
                            seen.append(new String(in.readNBytes(count), StandardCharsets.UTF_8));
                            line(in);
                        }
                        line(in);
                    } else if (length > 0) {
                        seen.append(" BODY ")
                                .append(new String(in.readNBytes(length), StandardCharsets.UTF_8));
                    }
                    log.add(seen.toString());
                    boolean refused = login && !signed;
                    if (!refused && ++passed == silentAt) {
                        if (dies) {
                            listener.close();
                        }
                        return;
                    }
                    String head = refused
                            ? "HTTP/1.1 407 Who\r\nProxy-Authenticate: Basic realm=\"" + name
                                    + "\"\r\n"
                            : "HTTP/1.1 200 OK\r\n";
                    String body = refused ? "no" : "from " + name;
                    out.write((head + "Content-Length: " + body.length() + "\r\n\r\n"
                            + (first.startsWith("HEAD ") ? "" : body))
                            .getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
            } catch (IOException ended) {
            }
        }
    }

    static void daemon(Runnable code) {
        var thread = new Thread(code);
        thread.setDaemon(true);
        thread.start();
    }

    static String line(InputStream in) throws IOException {
        var text = new ByteArrayOutputStream();
        for (int c; (c = in.read()) >= 0;) {
            if (c == '\n') {
                return text.toString(StandardCharsets.UTF_8).replace("\r", "");
            }
            text.write(c);
        }
        return null;
    }

    static Peer origin;
    /** The program's own {@code Proxy-Authorization}, if it sets one. */
    static String login;
    static final Map<Integer, String> names = new ConcurrentHashMap<>();
    /** What the selector answers next, the last of them for every later call. */
    static final Deque<List<Proxy>> routes = new ArrayDeque<>();

    static void routes(List<List<Proxy>> next) {
        routes.clear();
        routes.addAll(next);
    }

    static Peer peer(String name, boolean login) throws IOException {
        var peer = new Peer(name, login);
        names.put(peer.port(), name);
        return peer;
    }

    static void say(String text) {
        for (var name : names.entrySet()) {
            text = text.replace("127.0.0.1:" + name.getKey(), name.getValue());
        }
        System.out.println("  " + text.replaceAll("Java/[\\d._]+", "Java/V"));
    }

    static void request(String path, String method, String body) {
        try {
            var connection = (HttpURLConnection) URI.create(
                    "http://127.0.0.1:" + origin.port() + path).toURL().openConnection();
            connection.setReadTimeout(60000);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Proxy-Extra", "mine");
            connection.setRequestProperty("Cookie", "own=1");
            if (login != null) {
                connection.setRequestProperty("Proxy-Authorization", login);
            }
            if (body != null) {
                connection.setDoOutput(true);
                switch (body) {
                    case "fixed" -> connection.setFixedLengthStreamingMode(body.length());
                    case "chunked" -> connection.setChunkedStreamingMode(64);
                    default -> { }
                }
                try (var out = connection.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = connection.getResponseCode();
            var in = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            say(path + ": " + code + " "
                    + (in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            say(path + ": ! " + e.getClass().getSimpleName());
        }
    }

    static void end() {
        log.forEach(UrlHttpResent::say);
        log.clear();
    }

    public static void main(String[] args) throws Exception {
        origin = peer("origin", false);
        Authenticator.setDefault(new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                String name = names.get(getRequestingPort());
                say("asked for " + name);
                return new PasswordAuthentication(name, ("secret-" + name).toCharArray());
            }
        });
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                return routes.size() > 1 ? routes.removeFirst() : routes.getFirst();
            }

            @Override
            public void connectFailed(URI uri, SocketAddress address, IOException failed) {
                say("connectFailed " + uri.getPath());
            }
        });
        CookieHandler.setDefault(new CookieHandler() {
            @Override
            public Map<String, List<String>> get(URI uri, Map<String, List<String>> fields) {
                // The answer to the first request's challenge is not what is under test.
                if (!uri.getPath().equals("/one")) {
                    say("cookies asked for " + uri.getPath());
                }
                return Map.of("Cookie", List.of("handled=1"));
            }

            @Override
            public void put(URI uri, Map<String, List<String>> fields) {
            }
        });

        for (String next : new String[] {"direct", "open", "login"}) {
            for (String kind : new String[] {"GET", "HEAD", "kept", "fixed", "chunked"}) {
                System.out.println("== the proxy dies, then " + next + ", " + kind);
                var first = peer("first", true);
                var second = next.equals("direct") ? null : peer("second", next.equals("login"));
                routes(List.of(List.of(first.proxy(),
                        second == null ? Proxy.NO_PROXY : second.proxy())));
                request("/one", "GET", null);
                boolean post = !kind.equals("GET") && !kind.equals("HEAD");
                // The request after the login gets no answer, and nothing connects again.
                first.silentAt = 2;
                first.dies = true;
                request("/two", post ? "POST" : kind, post ? kind : null);
                request("/three", post ? "POST" : kind, post ? kind : null);
                end();
            }
        }

        System.out.println("== a login on trial, then a direct connection, then the proxy again");
        var trial = peer("trial", true);
        trial.silentAt = 1;
        routes(List.of(List.of(trial.proxy()), List.of(trial.proxy()), List.of(Proxy.NO_PROXY),
                List.of(trial.proxy())));
        request("/trial", "GET", null);
        request("/after", "GET", null);
        end();

        for (boolean login : new boolean[] {false, true}) {
            System.out.println("== a login on trial, then another proxy"
                    + (login ? " with a login" : "") + ", then the first again");
            var tried = peer("tried", true);
            var other = peer("other", login);
            tried.silentAt = 1;
            routes(List.of(List.of(tried.proxy()), List.of(tried.proxy()), List.of(other.proxy()),
                    login ? List.of(other.proxy()) : List.of(tried.proxy()),
                    List.of(tried.proxy())));
            request("/trial", "GET", null);
            request("/after", "GET", null);
            end();
        }

        for (String next : new String[] {"direct", "open"}) {
            System.out.println("== the program's own login, the proxy dies, then " + next);
            var first = peer("given", false);
            var second = next.equals("direct") ? null : peer("another", false);
            routes(List.of(List.of(first.proxy(),
                    second == null ? Proxy.NO_PROXY : second.proxy())));
            login = "Basic bWluZQ==";
            first.silentAt = 2;
            first.dies = true;
            request("/one", "GET", null);
            request("/two", "GET", null);
            login = null;
            end();
        }

        System.out.println("== the program's own login, one IPv6 address in two scopes");
        // Link-local addresses are told apart by their scopes alone; the loopback ignores them.
        var scoped = new Peer("scoped", false, "::1");
        routes(List.of(List.of(scoped.proxy("::1%1")), List.of(scoped.proxy("::1%1")),
                List.of(scoped.proxy("::1%2"))));
        login = "Basic bWluZQ==";
        scoped.silentAt = 2;
        request("/one", "GET", null);
        request("/two", "GET", null);
        login = null;
        end();

        System.out.println("== a direct connection ends, then a proxy");
        var later = peer("later", false);
        origin = peer("dropping", false);
        origin.silentAt = 2;
        routes(List.of(List.of(Proxy.NO_PROXY), List.of(Proxy.NO_PROXY), List.of(later.proxy())));
        request("/one", "GET", null);
        request("/two", "GET", null);
        end();
        System.exit(0);
    }
}
