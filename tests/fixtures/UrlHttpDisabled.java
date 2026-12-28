import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/**
 * {@code jdk.http.auth.proxying.disabledSchemes}, for {@code URL} and {@code HttpClient}. It is
 * read once, so {@code args} say which run this is: the case, and the property's value.
 */
public class UrlHttpDisabled {
    static final String PROPERTY = "jdk.http.auth.proxying.disabledSchemes";
    static final List<String> log = new CopyOnWriteArrayList<>();
    static volatile String challenges = "Proxy-Authenticate: Basic realm=\"p\"\r\n";
    static InetSocketAddress proxy;

    /** A proxy that asks for a login, and a server that does for paths with {@code /server}. */
    static void serve() throws IOException {
        var listener = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        proxy = new InetSocketAddress("127.0.0.1", listener.getLocalPort());
        daemon(() -> {
            try {
                while (true) {
                    var socket = listener.accept();
                    daemon(() -> answer(socket));
                }
            } catch (IOException ended) {
            }
        });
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

    static void answer(Socket socket) {
        try (socket) {
            var in = new BufferedInputStream(socket.getInputStream());
            var out = socket.getOutputStream();
            for (String first; (first = line(in)) != null;) {
                String login = "none";
                int length = 0;
                for (String field; (field = line(in)) != null && !field.isEmpty();) {
                    String lower = field.toLowerCase(Locale.ROOT);
                    if (lower.startsWith("content-length:")) {
                        length = Integer.parseInt(lower.substring(15).strip());
                    }
                    if (lower.startsWith("proxy-authorization:")
                            || lower.startsWith("authorization:")) {
                        login = field;
                    }
                }
                in.readNBytes(length);
                String path = first.split(" ")[1];
                log.add(path.substring(path.lastIndexOf('/') + 1) + " " + login);
                boolean server = path.contains("/server/");
                String head = !login.equals("none") ? "HTTP/1.1 200 OK\r\n"
                        : server ? "HTTP/1.1 401 Who\r\nWWW-Authenticate: Basic realm=\"s\"\r\n"
                                : "HTTP/1.1 407 Who\r\n" + challenges;
                String body = login.equals("none") ? "no" : "in";
                out.write((head + "Content-Length: " + body.length() + "\r\n\r\n" + body)
                        .getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (IOException ended) {
        }
    }

    static final Authenticator LOGIN = new Authenticator() {
        @Override
        protected PasswordAuthentication getPasswordAuthentication() {
            log.add("asked by " + getRequestorType());
            return new PasswordAuthentication("u", "p".toCharArray());
        }
    };

    static HttpClient client() {
        return HttpClient.newBuilder().proxy(ProxySelector.of(proxy)).authenticator(LOGIN).build();
    }

    static void say(String label, String result) {
        System.out.println(label + ": " + result + " " + log);
        log.clear();
    }

    static void client(HttpClient client, String name, String... fields) {
        var request = HttpRequest.newBuilder(URI.create("http://nohost.invalid/" + name));
        if (fields.length > 0) {
            request.headers(fields);
        }
        try {
            var answer = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            say("client " + name, answer.statusCode() + " " + answer.body());
        } catch (IOException | InterruptedException e) {
            say("client " + name, "! " + e.getClass().getSimpleName());
        }
    }

    static void url(String name, String body) {
        try {
            var connection = (HttpURLConnection) URI.create("http://nohost.invalid/" + name).toURL()
                    .openConnection(new Proxy(Proxy.Type.HTTP, proxy));
            read("url " + name, connection, body);
        } catch (IOException e) {
            say("url " + name, "! " + e.getClass().getSimpleName());
        }
    }

    static void read(String label, HttpURLConnection connection, String body) {
        try {
            if (body != null) {
                connection.setDoOutput(true);
                if (body.equals("fixed")) {
                    connection.setFixedLengthStreamingMode(body.length());
                }
                try (var out = connection.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = connection.getResponseCode();
            var in = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String text = in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
            say(label, code + " " + text);
            if (code >= 400) {
                connection.getInputStream();
            }
        } catch (IOException e) {
            say(label, "! " + e.getClass().getSimpleName());
        }
    }

    public static void main(String[] args) throws Exception {
        serve();
        Authenticator.setDefault(LOGIN);
        String value = args.length > 1 ? args[1] : null;
        switch (args[0]) {
            // The value is there before either has been used.
            case "both", "client" -> {
                if (value != null) {
                    System.setProperty(PROPERTY, value);
                }
                var first = client();
                client(first, "one");
                client(first, "two");
                if (args[0].equals("both")) {
                    url("one", null);
                    url("two", null);
                    url("kept", "kept");
                    url("fixed", "fixed");
                }
            }
            case "fields" -> {
                System.setProperty(PROPERTY, "Basic");
                var client = client();
                client(client, "basic", "Proxy-Authorization", "Basic dTpw");
                client(client, "lower", "proxy-authorization", "basic dTpw");
                client(client, "bare", "Proxy-Authorization", "BASIC");
                client(client, "other", "Proxy-Authorization", "Basicx dTpw");
                client(client, "bearer", "Proxy-Authorization", "Bearer t");
            }
            case "challenges" -> {
                System.setProperty(PROPERTY, "Basic");
                for (String schemes : new String[] {"BASIC realm=\"p\"", "Newauth x",
                        "Newauth x\r\nProxy-Authenticate: Basic realm=\"p\""}) {
                    challenges = "Proxy-Authenticate: " + schemes + "\r\n";
                    client(client(), "c");
                    url("u", null);
                }
            }
            // A server's login is no proxy's.
            case "server" -> {
                System.setProperty(PROPERTY, "Basic");
                client(client(), "server/one");
                url("server/two", null);
            }
            case "set-late" -> {
                var early = client();
                url("before", null);
                System.setProperty(PROPERTY, "Basic");
                client(early, "early");
                client(client(), "later");
                url("after", null);
            }
            case "cleared" -> {
                System.setProperty(PROPERTY, "Basic");
                var early = client();
                url("before", null);
                System.clearProperty(PROPERTY);
                client(early, "early");
                client(client(), "later");
                url("after", null);
            }
            // Each reads it when it is first made: a connection, and a built client.
            case "made" -> {
                var connection = (HttpURLConnection) URI.create("http://nohost.invalid/opened")
                        .toURL().openConnection(new Proxy(Proxy.Type.HTTP, proxy));
                var builder = HttpClient.newBuilder();
                System.setProperty(PROPERTY, "Basic");
                read("url opened", connection, null);
                client(builder.proxy(ProxySelector.of(proxy)).authenticator(LOGIN).build(),
                        "builder");
            }
            default -> throw new IllegalArgumentException(args[0]);
        }
        System.exit(0);
    }
}
