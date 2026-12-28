import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/**
 * A program's own {@code Proxy-Authorization} on a {@code URL} connection. {@code args[0]}, if
 * any, is the value of {@code jdk.http.auth.proxying.disabledSchemes}.
 */
public class UrlHttpOwnLogin {
    static final List<String> log = new CopyOnWriteArrayList<>();
    static int origin;
    static int a;
    static int b;

    /** A server that records the logins for a proxy that reach it, and redirects as asked. */
    static int peer(String name) throws IOException {
        var listener = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        daemon(() -> {
            try {
                while (true) {
                    var socket = listener.accept();
                    daemon(() -> serve(name, socket));
                }
            } catch (IOException ended) {
            }
        });
        return listener.getLocalPort();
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

    static void serve(String name, Socket socket) {
        try (socket) {
            var in = new BufferedInputStream(socket.getInputStream());
            for (String first; (first = line(in)) != null;) {
                var seen = new StringBuilder();
                int length = 0;
                boolean good = false;
                for (String field; (field = line(in)) != null && !field.isEmpty();) {
                    String lower = field.toLowerCase(Locale.ROOT);
                    if (lower.startsWith("content-length:")) {
                        length = Integer.parseInt(lower.substring(15).strip());
                    }
                    if (lower.startsWith("proxy-authorization:")) {
                        seen.append(" {").append(field.substring(20).strip()).append('}');
                        good |= field.endsWith("Z29vZA==") || field.endsWith("dTpw");
                    }
                }
                in.readNBytes(length);
                String[] parts = first.split(" ");
                String path = parts[1].replaceFirst("^http://[^/]*", "abs:");
                log.add(name + " " + parts[0] + " " + path.replaceAll(":\\d+", "") + seen);
                String status = "200 OK";
                if (!name.equals("origin") && path.contains("/need") && !good) {
                    status = "407 No\r\nProxy-Authenticate: Basic realm=\"r\"";
                } else if (path.contains("/go?")) {
                    status = "302 Found\r\nLocation: "
                            + parts[1].substring(parts[1].indexOf("/go?") + 4);
                }
                socket.getOutputStream().write(("HTTP/1.1 " + status
                        + "\r\nContent-Length: 0\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException ended) {
        }
    }

    static Proxy proxy(int port) {
        return new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", port));
    }

    static Authenticator login(String user) {
        return new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                log.add("asked " + getRequestorType());
                return user == null ? null : new PasswordAuthentication(user, "p".toCharArray());
            }
        };
    }

    /** {@code body} is null for a GET; the fields are names and values in turn. */
    static void run(String label, String address, String body, Authenticator own,
            String... fields) {
        String result;
        try {
            var connection = (HttpURLConnection) URI.create(address).toURL().openConnection();
            if (own != null) {
                connection.setAuthenticator(own);
            }
            for (int i = 0; i < fields.length; i += 2) {
                connection.addRequestProperty(fields[i], fields[i + 1]);
            }
            if (body != null) {
                connection.setDoOutput(true);
                if (body.equals("fixed")) {
                    connection.setFixedLengthStreamingMode(body.length());
                }
                try (var out = connection.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            result = connection.getResponseCode() + " "
                    + connection.getRequestProperty("Proxy-Authorization");
        } catch (IOException e) {
            result = e.getClass().getSimpleName();
        }
        System.out.println(label + ": " + result + " " + log);
        log.clear();
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            System.setProperty("jdk.http.auth.proxying.disabledSchemes", args[0]);
        }
        origin = peer("origin");
        a = peer("A");
        b = peer("B");
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                String host = uri.getHost();
                if (host.equals("127.0.0.1")) {
                    return List.of(Proxy.NO_PROXY);
                }
                if (host.startsWith("dead")) {
                    return List.of(proxy(1), proxy(b));
                }
                return List.of(proxy(host.startsWith("second") ? b : a));
            }

            @Override
            public void connectFailed(URI uri, SocketAddress address, IOException failed) {
            }
        });
        String name = "Proxy-Authorization";
        String good = "Basic Z29vZA==";
        String bad = "Basic YmFk";
        String first = "http://first.invalid";
        String direct = "http://127.0.0.1:" + origin;

        run("sent", first + "/x", null, null, name, good);
        run("name as written", first + "/x", null, null, "proxy-authorization", good);
        run("two values", first + "/x", null, null, name, bad, name, good);
        run("direct", direct + "/x", null, null, name, good);
        run("needed", first + "/need", null, null, name, good);
        run("refused", first + "/need", null, null, name, bad);
        run("accepted, authenticator", first + "/need", null, login("u"), name, good);
        run("refused, authenticator", first + "/need", null, login("u"), name, bad);
        run("refused, no login", first + "/need", null, login(null), name, bad);
        run("another scheme", first + "/x", null, null, name, "Bearer t");
        run("scheme alone", first + "/x", null, null, name, "Basic");
        run("empty", first + "/x", null, null, name, "");
        run("kept body", first + "/x", "kept", null, name, good);
        run("fixed body", first + "/x", "fixed", null, name, good);
        run("fixed body refused", first + "/need", "fixed", login("u"), name, bad);

        // The route of a redirect decides.
        run("same proxy", first + "/go?http://other.invalid/x", null, null, name, good);
        run("second proxy", first + "/go?http://second.invalid/x", null, null, name, good);
        run("direct after", first + "/go?" + direct + "/x", null, null, name, good);
        run("direct first", direct + "/go?" + first + "/x", null, null, name, good);
        run("second and back",
                first + "/go?http://second.invalid/go?" + first + "/x", null, null, name, good);
        run("direct and back",
                first + "/go?" + direct + "/go?" + first + "/x", null, null, name, good);
        run("post redirected", first + "/go?" + first + "/x", "kept", null, name, good);
        run("first proxy unreached", "http://dead.invalid/x", null, null, name, good);
        run("redirected to need", first + "/go?" + first + "/need", null, login("u"), name, good);
        run("refused, redirected",
                first + "/need/go?" + first + "/x", null, login("u"), name, bad);

        // The default authenticator, whose accepted login is kept for the proxy.
        Authenticator.setDefault(login("u"));
        run("refused, default", first + "/need", null, null, name, bad);
        run("after, none", first + "/x", null, null);
        run("after, own", first + "/x", null, null, name, bad);
        run("after, another scheme", first + "/x", null, null, name, "Bearer t");
        run("after, direct", direct + "/x", null, null, name, good);
        System.exit(0);
    }
}
