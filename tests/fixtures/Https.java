import javax.net.ssl.HandshakeCompletedListener;
import javax.net.ssl.SSLSocket;
import java.net.SocketException;
import java.io.OutputStream;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.io.FilterInputStream;
import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocketFactory;

/**
 * The `https` programs and what they share. Each is run as its own main class, against the peers
 * of `tests/tls/https-server.py`; `status.py` compiles a fixture by itself, so they are one file.
 */
public class Https {
    /** The tests start each program as its own main class; this runs the one named. */
    public static void main(String[] args) throws Exception {
        String[] rest = java.util.Arrays.copyOfRange(args, 1, args.length);
        switch (args[0]) {
            case "Refusals" -> HttpsRefusals.main(rest);
            case "Requests" -> HttpsRequests.main(rest);
            case "Verifiers" -> HttpsVerifiers.main(rest);
            case "Rules" -> HttpsRules.main(rest);
            case "Phases" -> HttpsPhases.main(rest);
            case "Callbacks" -> HttpsCallbacks.main(rest);
            case "Kept" -> HttpsKept.main(rest);
            case "Socks" -> HttpsSocks.main(rest);
            case "Trace" -> HttpsTrace.main(rest);
            case "UploadEnded" -> HttpsUploadEnded.main(rest);
            default -> HttpsFloor.main(rest);
        }
    }
}

/** What the `https` fixtures share: the peers of `tests/tls/https-server.py` and their log. */
class HttpsPeers {
    static final boolean COMPILED = System.getProperty("java.vm.name").equals("brolgac");
    static final Map<String, Integer> CONNECTIONS = new HashMap<>();

    private static final Map<String, Integer> PORTS = peers();

    /** This run's own peers and log. */
    private static Map<String, Integer> peers() {
        String control = System.getenv("TLS_CONTROL_PORT");
        Map<String, Integer> ports = new HashMap<>();
        for (String line : fetch(Integer.parseInt(control), "/new").split("\n")) {
            int space = line.indexOf(' ');
            ports.put(line.substring(0, space), Integer.parseInt(line.substring(space + 1)));
        }
        return ports;
    }

    /**
     * A GET over a bare socket, so that neither library's HTTP client, nor anything a program has
     * set for it, has a part in reaching the peers' own port.
     */
    private static String fetch(int port, String path) {
        try (var socket = new Socket(Proxy.NO_PROXY)) {
            socket.connect(new InetSocketAddress("127.0.0.1", port));
            socket.getOutputStream().write(("GET " + path + " HTTP/1.1\r\n\r\n").getBytes());
            String answer = new String(socket.getInputStream().readAllBytes());
            return answer.substring(answer.indexOf("\r\n\r\n") + 4);
        } catch (IOException thrown) {
            throw new AssertionError(thrown);
        }
    }

    static int port(String name) {
        return PORTS.get(name);
    }

    static String url(String peer, String path) {
        return "https://localhost:" + port(peer) + path.replace("~good~", "" + port("good"))
                .replace("~other~", "" + port("other"));
    }

    static InetSocketAddress address(String peer) {
        return new InetSocketAddress("127.0.0.1", port(peer));
    }

    static ProxySelector through(String proxy) {
        return ProxySelector.of(address(proxy));
    }

    static Proxy proxy(String proxy) {
        return new Proxy(Proxy.Type.HTTP, address(proxy));
    }

    /** The class of what was thrown; the two libraries word their messages differently. */
    static String kind(Throwable thrown) {
        if (thrown instanceof SSLHandshakeException) {
            return "SSLHandshakeException";
        }
        return thrown instanceof SSLException ? "SSLException" : thrown.getClass().getName();
    }

    static HttpRequest.Builder request(String url) {
        // Room for many requests at once while every allocation collects.
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(System.getenv("JRT_GC_STRESS") == null ? 60 : 300));
    }

    static String send(HttpClient client, HttpRequest request) {
        try {
            HttpResponse<String> answer = client.send(request,
                    HttpResponse.BodyHandlers.ofString());
            return answer.statusCode() + " " + answer.body();
        } catch (IOException | InterruptedException thrown) {
            return kind(thrown);
        }
    }

    static String get(HttpClient client, String url) {
        return send(client, request(url).build());
    }

    static HttpsURLConnection open(String url) throws IOException {
        return (HttpsURLConnection) URI.create(url).toURL().openConnection(Proxy.NO_PROXY);
    }

    static String read(HttpURLConnection connection) {
        try {
            connection.setReadTimeout(60_000);
            int status = connection.getResponseCode();
            if (status >= 400) {
                return "" + status;
            }
            try (var body = connection.getInputStream()) {
                return status + " " + new String(body.readAllBytes());
            }
        } catch (IOException thrown) {
            return kind(thrown);
        }
    }

    static String read(String url) {
        try {
            return read(open(url));
        } catch (IOException thrown) {
            return kind(thrown);
        }
    }

    /** Empties the log, where what the peers saw is not part of the comparison. */
    static void forget() {
        fetch(port("plain"), "/log");
    }

    /** What the peers saw since the last call, connections numbered as they first show. */
    static String saw() {
        StringBuilder seen = new StringBuilder();
        for (String line : fetch(port("plain"), "/log").split("\n")) {
            String[] parts = line.split(" ", 3);
            if (parts.length == 3 && parts[1].matches("c[0-9]+\\.[0-9]+")) {
                int dot = parts[1].indexOf('.');
                int number = CONNECTIONS.computeIfAbsent(parts[1].substring(0, dot),
                        key -> CONNECTIONS.size() + 1);
                line = parts[0] + " #" + number + parts[1].substring(dot) + " " + parts[2];
            }
            for (var peer : PORTS.entrySet()) {
                line = line.replace(":" + peer.getValue(), ":" + peer.getKey());
            }
            seen.append("    ").append(line).append('\n');
        }
        return seen.toString().isBlank() ? "    nothing\n" : seen.toString();
    }

    /** How the client ended the connection of its `/goodbye`. */
    static String ended() {
        return fetch(port("plain"), "/ended");
    }

    /** A server whose root is not trusted is refused. */
    static void unknownRootRefused() {
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        String sent = get(client, url("unknown", "/ok"));
        if (!sent.equals("SSLHandshakeException")) {
            throw new AssertionError("unknown root: " + sent);
        }
    }

    static void show(String what, String outcome) {
        System.out.println(what + ": " + outcome);
        System.out.print(saw());
    }
}

/** No byte of a request goes to a server that was refused, however it was refused. */
class HttpsRefusals extends HttpsPeers {
    static String later(HttpClient client, HttpRequest request) throws InterruptedException {
        try {
            return "" + client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).get()
                    .statusCode();
        } catch (ExecutionException thrown) {
            return kind(thrown.getCause());
        }
    }

    static String connect(String url) {
        try {
            HttpsURLConnection connection = open(url);
            connection.setReadTimeout(60_000);
            connection.connect();
            return "connected";
        } catch (IOException thrown) {
            return kind(thrown);
        }
    }

    static String post(String url) {
        try {
            HttpsURLConnection connection = open(url);
            connection.setRequestProperty("Authorization", "Basic c2VjcmV0");
            connection.setRequestProperty("Cookie", "session=secret");
            connection.setDoOutput(true);
            try (var body = connection.getOutputStream()) {
                body.write("secret".getBytes());
            }
            return "" + connection.getResponseCode();
        } catch (IOException thrown) {
            return kind(thrown);
        }
    }

    public static void main(String[] args) throws Exception {
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        for (String peer : new String[] {"unknown", "wrongname", "expired"}) {
            show(peer + " send", get(client, url(peer, "/ok")));
            show(peer + " sendAsync", later(client, request(url(peer, "/ok")).build()));
            show(peer + " secrets", send(client, request(url(peer, "/ok"))
                    .header("Authorization", "Basic c2VjcmV0").header("Cookie", "session=secret")
                    .POST(HttpRequest.BodyPublishers.ofString("secret")).build()));
            show(peer + " openStream", read(url(peer, "/ok")));
            show(peer + " connect", connect(url(peer, "/ok")));
            show(peer + " post", post(url(peer, "/ok")));
        }
        show("after refusals", get(client, url("good", "/ok")));

        // A server that speaks plain http: nothing is said to it in the clear. How often a client
        // tries again after a hang-up differs, so what these peers saw is left out.
        for (String peer : new String[] {"plain", "hangup", "hangup_hello"}) {
            String sent = get(client, url(peer, "/ok"));
            String opened = read(url(peer, "/ok"));
            boolean tls = sent.startsWith("SSL") && opened.startsWith("SSL");
            System.out.println(peer + ": " + (peer.equals("plain") ? "tls " + tls
                    : sent + " " + opened));
            forget();
        }

        // The second connection of a GET that got no answer is checked like the first.
        show("retry send", get(client, url("flip", "/drop")));
        show("retry openStream", read(url("flip", "/drop")));

        for (String proxy : new String[] {"proxy_refuse", "proxy_drop"}) {
            HttpClient tunnelled = HttpClient.newBuilder().proxy(through(proxy)).build();
            try {
                tunnelled.send(request(url("good", "/ok")).build(),
                        HttpResponse.BodyHandlers.ofString());
            } catch (IOException thrown) {
                show(proxy + " send", thrown.getClass().getName() + " " + thrown.getMessage());
            }
            try {
                var connection = java.net.URI.create(url("good", "/ok")).toURL()
                        .openConnection(proxy(proxy));
                connection.getInputStream();
            } catch (IOException thrown) {
                show(proxy + " openStream",
                        thrown.getClass().getName() + " " + thrown.getMessage());
            }
        }
        HttpClient tunnelled = HttpClient.newBuilder().proxy(through("proxy")).build();
        show("tunnel to a wrong name", get(tunnelled, url("wrongname", "/ok")));

    }
}

/** Answers, bodies, redirects, cookies, logins, pooling and what a connection says of itself. */
class HttpsRequests extends HttpsPeers {
    static HttpClient.Builder builder() {
        return HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1);
    }

    static void bodies() {
        for (String path : new String[] {"/drop", "/drop-notify", "/length?whole-reset",
                "/length?whole-notify", "/length?short-reset", "/length?short-notify",
                "/chunked?whole-reset", "/chunked?whole-notify", "/chunked?short-reset",
                "/chunked?short-notify", "/chunked?inside-notify", "/close?whole-notify"}) {
            String sent = get(builder().build(), url("good", path));
            // Which IOException a cut answer gives differs.
            show(path + " send", sent.startsWith("200") ? sent : "failed");
            String opened = read(url("good", path));
            show(path + " openStream", opened.startsWith("200") ? opened : "failed");
        }
        for (String path : new String[] {"/cut-head?reset", "/cut-head?notify"}) {
            String sent = get(builder().build(), url("good", path));
            show(path + " send", sent.startsWith("200") ? sent : "failed");
        }
        forget();
    }

    static void redirects() {
        for (var policy : HttpClient.Redirect.values()) {
            HttpClient client = builder().followRedirects(policy).build();
            for (String from : new String[] {url("good", "/redirect?302,http://localhost:"
                    + port("plain") + "/ok"), "http://localhost:" + port("plain")
                    + "/redirect?302,https://localhost:" + port("good") + "/ok",
                    url("good", "/redirect?307,https://localhost:~other~/ok")}) {
                show(policy + " redirect", send(client, request(from)
                        .header("Authorization", "Basic c2VjcmV0").header("Cookie", "a=b")
                        .build()));
            }
        }
        show("url down", read(url("good", "/redirect?302,http://localhost:" + port("plain")
                + "/ok")));
        try {
            var up = (HttpURLConnection) URI.create("http://localhost:" + port("plain")
                    + "/redirect?302,https://localhost:" + port("good") + "/ok").toURL()
                    .openConnection();
            show("url up", read(up) + " " + up.getURL().getProtocol());
            HttpsURLConnection across =
                    open(url("good", "/redirect?302,https://localhost:~other~/ok"));
            across.setRequestProperty("Authorization", "Basic c2VjcmV0");
            show("url across", read(across) + " " + across.getURL().getPath());
        } catch (IOException thrown) {
            show("url redirect", kind(thrown));
        }
    }

    static void cookies() {
        HttpClient client = builder().cookieHandler(new CookieManager()).build();
        show("set", get(client, url("good", "/set-cookie")));
        show("over https", get(client, url("good", "/ok")));
        show("over http", get(client, "http://localhost:" + port("plain") + "/ok"));
        CookieHandler.setDefault(new CookieManager());
        show("url set", read(url("good", "/set-cookie")));
        show("url over https", read(url("good", "/ok")));
        try {
            show("url over http", read((HttpURLConnection) URI
                    .create("http://localhost:" + port("plain") + "/ok").toURL().openConnection()));
        } catch (IOException thrown) {
            show("url over http", kind(thrown));
        }
        CookieHandler.setDefault(null);
    }

    static void logins() {
        Authenticator authenticator = new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                System.out.println("  asked " + getRequestorType() + " " + getRequestingProtocol()
                        + " " + getRequestingHost() + " " + (getRequestingPort() == port("good"))
                        + " " + getRequestingScheme() + " " + getRequestingPrompt());
                return new PasswordAuthentication("user", "secret".toCharArray());
            }
        };
        HttpClient client = builder().authenticator(authenticator).build();
        show("login", get(client, url("good", "/login")));
        show("login again", get(client, url("good", "/login")));
        show("elsewhere", get(client, url("other", "/ok")));
        Authenticator.setDefault(authenticator);
        show("url login", read(url("good", "/login")));
        show("url elsewhere", read(url("other", "/ok")));
        Authenticator.setDefault(null);
        // Tunnel logins are off unless a property says otherwise, the request's own with them.
        HttpClient tunnelled = builder().authenticator(authenticator)
                .proxy(through("proxy_login")).build();
        show("tunnel 407", get(tunnelled, url("good", "/ok")));
        show("tunnel own basic", send(tunnelled, request(url("good", "/ok"))
                .header("Proxy-Authorization", "Basic cHJveHk6cGFzcw==").build()));
        show("tunnel own other", send(tunnelled, request(url("good", "/ok"))
                .header("Proxy-Authorization", "Bearer token").build()));
    }

    static void pooling() {
        HttpClient client = builder().build();
        for (int round = 0; round < 2; round++) {
            show("client good", get(client, url("good", "/ok")));
            show("client address", get(client, "https://127.0.0.1:" + port("good") + "/ok"));
            show("client other", get(client, url("other", "/ok")));
        }
        for (int round = 0; round < 2; round++) {
            show("url good", read(url("good", "/ok")));
            show("url address", read("https://127.0.0.1:" + port("good") + "/ok"));
            show("url other", read(url("other", "/ok")));
        }
        HttpClient tunnelled = builder().proxy(through("proxy")).build();
        for (int round = 0; round < 2; round++) {
            show("tunnel good", get(tunnelled, url("good", "/ok")));
            show("tunnel other", get(tunnelled, url("other", "/ok")));
        }
        for (int round = 0; round < 2; round++) {
            try {
                var connection = (HttpsURLConnection) URI.create(url("good", "/ok")).toURL()
                        .openConnection(proxy("proxy"));
                show("url tunnel", read(connection) + " " + connection.usingProxy());
            } catch (IOException thrown) {
                show("url tunnel", kind(thrown));
            }
        }
    }

    static void many() throws Exception {
        HttpClient client = builder().build();
        byte[] large = new byte[100_000];
        Arrays.fill(large, (byte) 'x');
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<String>> outcomes = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                String peer = i % 3 == 0 ? "tls12" : i % 3 == 1 ? "tls13" : "other";
                outcomes.add(threads.submit(() -> get(client, url(peer, "/ok"))));
                outcomes.add(threads.submit(() -> read(url(peer, "/ok"))));
                outcomes.add(threads.submit(() -> {
                    String echoed = send(client, request(url(peer, "/echo"))
                            .POST(HttpRequest.BodyPublishers.ofByteArray(large)).build());
                    return "echo " + (echoed.length() == 100_004 ? "whole" : echoed);
                }));
            }
            int[] counts = new int[4];
            for (var outcome : outcomes) {
                String text = outcome.get();
                int kind = switch (text) {
                    case "200 ok tls12" -> 0;
                    case "200 ok tls13" -> 1;
                    case "200 ok other" -> 2;
                    case "echo whole" -> 3;
                    default -> throw new AssertionError(text);
                };
                counts[kind]++;
            }
            System.out.println("many: " + Arrays.toString(counts));
        }
        List<CompletableFuture<HttpResponse<String>>> later = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            later.add(client.sendAsync(request(url("good", "/ok")).build(),
                    HttpResponse.BodyHandlers.ofString()));
        }
        for (var one : later) {
            if (one.get().statusCode() != 200) {
                throw new AssertionError("a request failed");
            }
        }
        forget();
        HttpsURLConnection upload = open(url("good", "/echo"));
        upload.setDoOutput(true);
        upload.setChunkedStreamingMode(1000);
        try (var body = upload.getOutputStream()) {
            body.write(large);
        }
        System.out.println("chunked upload: " + read(upload).length());
        HttpsURLConnection fixed = open(url("good", "/echo"));
        fixed.setDoOutput(true);
        fixed.setFixedLengthStreamingMode(large.length);
        try (var body = fixed.getOutputStream()) {
            body.write(large);
        }
        System.out.println("fixed upload: " + read(fixed).length());
        forget();
    }

    static void state(String when, HttpsURLConnection connection) {
        try {
            System.out.println(when + ": " + connection.getCipherSuite().startsWith("TLS_") + " "
                    + connection.getSSLSession().isPresent());
        } catch (IllegalStateException thrown) {
            System.out.println(when + ": " + thrown.getMessage());
        }
    }

    static void sessions() throws IOException, InterruptedException, NoSuchAlgorithmException {
        for (String peer : new String[] {"tls12", "tls13"}) {
            HttpResponse<String> answer = builder().build().send(request(url(peer, "/ok")).build(),
                    HttpResponse.BodyHandlers.ofString());
            SSLSession session = answer.sslSession().orElseThrow();
            System.out.println(session.getProtocol() + " " + session.getPeerHost() + " "
                    + (session.getPeerPort() == port(peer)) + " " + session.isValid() + " "
                    + session.getCipherSuite().startsWith("TLS_"));
        }
        System.out.println(builder().build().send(
                request("http://localhost:" + port("plain") + "/ok").build(),
                HttpResponse.BodyHandlers.ofString()).sslSession().isPresent());
        HttpsURLConnection connection = open(url("good", "/ok"));
        state("before", connection);
        connection.connect();
        state("connected", connection);
        connection.getResponseCode();
        state("answered", connection);
        var body = connection.getInputStream();
        body.readAllBytes();
        state("read", connection);
        body.close();
        state("closed", connection);
        connection.disconnect();
        state("disconnected", connection);
        HttpsURLConnection missing = open(url("good", "/nothing"));
        System.out.println(missing.getResponseCode() + " " + missing.getErrorStream().available());
        state("404", missing);

        SSLContext context = SSLContext.getDefault();
        HttpClient client = builder().build();
        System.out.println(context.getProtocol() + " " + (context == SSLContext.getDefault()) + " "
                + (client.sslContext() == context) + " "
                + Arrays.toString(client.sslParameters().getProtocols()) + " "
                + Arrays.toString(context.getDefaultSSLParameters().getProtocols()) + " "
                + new SSLParameters().getProtocols());
        for (String[] protocols : new String[][] {{"TLSv1.2"}, {"TLSv1.3"},
                {"TLSv1.3", "TLSv1.1"}, {"TLSv1.1"}, {"DTLSv1.2"}, {}, {"bogus"}, {"tlsv1.3"}}) {
            SSLParameters parameters = new SSLParameters();
            parameters.setProtocols(protocols);
            HttpClient limited = builder().sslContext(context).sslParameters(parameters).build();
            parameters.setProtocols(new String[] {"TLSv1.2"});
            String outcome;
            try {
                outcome = limited.send(request(url("good", "/ok")).build(),
                        HttpResponse.BodyHandlers.ofString()).sslSession().orElseThrow()
                        .getProtocol();
            } catch (IOException | IllegalArgumentException thrown) {
                outcome = kind(thrown);
            }
            System.out.println(Arrays.toString(protocols) + " " + outcome + " "
                    + Arrays.toString(limited.sslParameters().getProtocols()));
        }
        forget();
    }

    public static void main(String[] args) throws Exception {
        HttpClient client = builder().build();
        for (String peer : new String[] {"good", "tls12", "tls13"}) {
            show(peer + " send", get(client, url(peer, "/ok")));
            show(peer + " openStream", read(url(peer, "/ok")));
        }
        show("head", send(client, request(url("good", "/ok")).HEAD().build()));
        bodies();
        redirects();
        cookies();
        logins();
        pooling();
        many();
        sessions();
    }
}

/** A program's verifier and socket factory, and that they change no other connection. */
class HttpsVerifiers extends HttpsPeers {
    static HostnameVerifier saying(boolean answer) {
        return (host, session) -> {
            System.out.println("  asked " + host + " " + session.getPeerHost() + " "
                    + session.getProtocol().startsWith("TLS"));
            return answer;
        };
    }

    static String with(String url, HostnameVerifier verifier) throws IOException {
        HttpsURLConnection connection = open(url);
        connection.setHostnameVerifier(verifier);
        try {
            return read(connection);
        } catch (RuntimeException thrown) {
            return kind(thrown) + " of " + kind(thrown.getCause()) + " "
                    + thrown.getCause().getMessage();
        }
    }

    /** Asks the real factory, in one of the ways a program's own may. */
    static class Wrapping extends SSLSocketFactory {
        final SSLSocketFactory real = (SSLSocketFactory) SSLSocketFactory.getDefault();
        final String kind;
        Runnable hook = () -> { };
        boolean quiet;
        /** Counted down as a handshake begins to read, for the kind that hands one out under way. */
        private final CountDownLatch reading = new CountDownLatch(1);

        Wrapping(String kind) {
            this.kind = kind;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return new String[0];
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return new String[0];
        }

        @Override
        public Socket createSocket() throws IOException {
            if (!quiet) {
                System.out.println("  create");
            }
            return switch (kind) {
                case "plain", "shaken" -> new Socket();
                case "begun" -> new Socket() {
                    @Override
                    public InputStream getInputStream() throws IOException {
                        return new FilterInputStream(super.getInputStream()) {
                            @Override
                            public int read(byte[] bytes, int offset, int length) throws IOException {
                                reading.countDown();
                                return super.read(bytes, offset, length);
                            }
                        };
                    }
                };
                case "throws" -> throw new IOException("mine");
                default -> real.createSocket();
            };
        }

        @Override
        public Socket createSocket(Socket socket, String host, int port, boolean autoClose)
                throws IOException {
            if (!quiet) {
                System.out.println("  layer " + host + " " + autoClose + " "
                        + socket.isConnected());
            }
            hook.run();
            // The name the socket checks is not the one that was asked for.
            String checked = kind.equals("renames") ? "wrong.invalid" : host;
            Socket made = real.createSocket(socket, checked, port, autoClose);
            if (kind.equals("shaken")) {
                ((javax.net.ssl.SSLSocket) made).startHandshake();
            }
            if (kind.equals("begun")) {
                Thread.ofPlatform().daemon().start(() -> {
                    try {
                        ((javax.net.ssl.SSLSocket) made).startHandshake();
                    } catch (IOException reportedToTheCaller) {
                        // The client's own call on this handshake fails too.
                    }
                });
                try {
                    reading.await();
                } catch (InterruptedException impossible) {
                    throw new AssertionError(impossible);
                }
            }
            return made;
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return real.createSocket(host, port);
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress local, int localPort)
                throws IOException {
            return real.createSocket(host, port, local, localPort);
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return real.createSocket(host, port);
        }

        @Override
        public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort)
                throws IOException {
            return real.createSocket(host, port, local, localPort);
        }
    }

    static String made(String url, String kind, HostnameVerifier verifier, String proxy)
            throws IOException {
        HttpsURLConnection connection = proxy == null ? open(url)
                : (HttpsURLConnection) URI.create(url).toURL().openConnection(proxy(proxy));
        connection.setSSLSocketFactory(new Wrapping(kind));
        if (verifier != null) {
            connection.setHostnameVerifier(verifier);
        }
        return read(connection);
    }

    /**
     * What {@code https.protocols} does to a factory's socket that has not begun its handshake, has
     * one under way, or has done it, with a server of one version. For a socket that has begun, with
     * a TLS 1.2 server, a JVM's outcome depends on the server's settings. So those rows are compared
     * only where the list leaves TLS 1.2 out, and then only as refused.
     */
    static void versions() throws IOException {
        for (String server : new String[] {"tls12", "tls13"}) {
            for (String listed : new String[] {null, "TLSv1.2", "TLSv1.3", "TLSv1.1"}) {
                for (String kind : new String[] {"plain", "begun", "shaken"}) {
                    if (listed == null) {
                        System.clearProperty("https.protocols");
                    } else {
                        System.setProperty("https.protocols", listed);
                    }
                    forget();
                    Wrapping factory = new Wrapping(kind);
                    factory.quiet = true;
                    HttpsURLConnection connection = open(url(server, "/once"));
                    connection.setSSLSocketFactory(factory);
                    String outcome = read(connection);
                    boolean answered = outcome.startsWith("200");
                    boolean sent = saw().contains("GET");
                    String row = server + " " + listed + " " + kind + ": ";
                    boolean renegotiates = server.equals("tls12") && !kind.equals("plain");
                    if (renegotiates && (listed == null || listed.equals("TLSv1.2"))) {
                        if (COMPILED && !answered) {
                            throw new AssertionError(row + outcome);
                        }
                        continue;
                    }
                    if (COMPILED && !answered && !outcome.equals("SSLHandshakeException")) {
                        throw new AssertionError(row + outcome);
                    }
                    // Refused means that no request has left either.
                    if (COMPILED && !answered && sent) {
                        throw new AssertionError(row + "refused after a request was sent");
                    }
                    System.out.println(row + (answered ? outcome : "refused"));
                }
            }
        }
        System.clearProperty("https.protocols");
        forget();
    }

    /**
     * A socket that its factory has restricted to TLS 1.3, under a list naming both. This library
     * keeps the restriction on a socket of its own. A program's own socket is given the list.
     */
    static void narrowed(boolean wrapped) throws IOException {
        System.setProperty("https.protocols", "TLSv1.2,TLSv1.3");
        forget();
        Wrapping factory = new Wrapping("plain") {
            @Override
            public Socket createSocket(Socket socket, String host, int port, boolean autoClose)
                    throws IOException {
                SSLSocket made = (SSLSocket) super.createSocket(socket, host, port, autoClose);
                made.setEnabledProtocols(new String[] {"TLSv1.3"});
                return wrapped ? new Own(made, "passes") : made;
            }
        };
        factory.quiet = true;
        HttpsURLConnection connection = open(url("tls12", "/once"));
        connection.setSSLSocketFactory(factory);
        if (wrapped) {
            connection.setHostnameVerifier((host, session) -> true);
        }
        String outcome = read(connection);
        if (wrapped) {
            System.out.println("narrowed, own: " + outcome);
        } else if (COMPILED && !outcome.equals("SSLHandshakeException")) {
            throw new AssertionError("narrowed: " + outcome);
        }
    }

    /**
     * A program's own socket around a real one. {@code says} is what it does with a list of
     * protocols, or what its session says.
     */
    static final class Own extends SSLSocket {
        final SSLSocket real;
        final String says;
        final StringBuilder calls = new StringBuilder();

        Own(SSLSocket real, String says) {
            this.real = real;
            this.says = says;
        }

        @Override
        public void setEnabledProtocols(String[] names) {
            calls.append(" set['").append(String.join("','", names)).append("']");
            switch (says) {
                case "iae" -> throw new IllegalArgumentException("mine");
                case "ise" -> throw new IllegalStateException("mine");
                case "uoe" -> throw new UnsupportedOperationException("mine");
                case "error" -> throw new AssertionError("mine");
                case "ignores" -> { }
                default -> real.setEnabledProtocols(names);
            }
        }

        @Override
        public void startHandshake() throws IOException {
            calls.append(" start");
            real.startHandshake();
        }

        @Override
        public SSLSession getSession() {
            SSLSession session = real.getSession();
            if (says.equals("no session")) {
                return null;
            }
            if (!says.startsWith("protocol ")) {
                return session;
            }
            return new Saying(session, says.equals("protocol null") ? null : says.substring(9));
        }

        @Override
        public String[] getSupportedCipherSuites() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String[] getEnabledCipherSuites() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String[] getSupportedProtocols() {
            return real.getSupportedProtocols();
        }

        @Override
        public String[] getEnabledProtocols() {
            return real.getEnabledProtocols();
        }

        @Override
        public boolean getUseClientMode() {
            return real.getUseClientMode();
        }

        @Override
        public boolean getNeedClientAuth() {
            return real.getNeedClientAuth();
        }

        @Override
        public boolean getWantClientAuth() {
            return real.getWantClientAuth();
        }

        @Override
        public boolean getEnableSessionCreation() {
            return real.getEnableSessionCreation();
        }

        @Override
        public SSLParameters getSSLParameters() {
            return real.getSSLParameters();
        }

        @Override
        public boolean isClosed() {
            return real.isClosed();
        }

        @Override
        public boolean isInputShutdown() {
            return real.isInputShutdown();
        }

        @Override
        public boolean isOutputShutdown() {
            return real.isOutputShutdown();
        }

        @Override
        public boolean isConnected() {
            return real.isConnected();
        }

        @Override
        public InetAddress getInetAddress() {
            return real.getInetAddress();
        }

        @Override
        public int getPort() {
            return real.getPort();
        }

        @Override
        public void setEnabledCipherSuites(String[] value) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void addHandshakeCompletedListener(HandshakeCompletedListener value) {
            // OpenJDK's client adds one. No answer depends on it, so nothing is passed on.
        }

        @Override
        public void removeHandshakeCompletedListener(HandshakeCompletedListener value) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setUseClientMode(boolean value) {
            real.setUseClientMode(value);
        }

        @Override
        public void setNeedClientAuth(boolean value) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setWantClientAuth(boolean value) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setEnableSessionCreation(boolean value) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void setSSLParameters(SSLParameters value) {
            real.setSSLParameters(value);
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return real.getInputStream();
        }

        @Override
        public OutputStream getOutputStream() throws IOException {
            return real.getOutputStream();
        }

        @Override
        public int getSoTimeout() throws SocketException {
            return real.getSoTimeout();
        }

        @Override
        public void close() throws IOException {
            real.close();
        }

        @Override
        public void shutdownInput() throws IOException {
            real.shutdownInput();
        }

        @Override
        public void shutdownOutput() throws IOException {
            real.shutdownOutput();
        }

        @Override
        public void setSoTimeout(int value) throws SocketException {
            real.setSoTimeout(value);
        }

        @Override
        public void setTcpNoDelay(boolean value) throws SocketException {
            real.setTcpNoDelay(value);
        }
    }

    /** A session that says another protocol than the connection's. */
    static final class Saying implements SSLSession {
        final SSLSession real;
        final String protocol;

        Saying(SSLSession real, String protocol) {
            this.real = real;
            this.protocol = protocol;
        }

        @Override
        public byte[] getId() {
            return real.getId();
        }
        @Override
        public long getCreationTime() {
            return real.getCreationTime();
        }
        @Override
        public long getLastAccessedTime() {
            return real.getLastAccessedTime();
        }
        @Override
        public void invalidate() {
            real.invalidate();
        }
        @Override
        public boolean isValid() {
            return real.isValid();
        }
        @Override
        public String getCipherSuite() {
            return real.getCipherSuite();
        }
        @Override
        public String getProtocol() {
            return protocol;
        }
        @Override
        public String getPeerHost() {
            return real.getPeerHost();
        }
        @Override
        public int getPeerPort() {
            return real.getPeerPort();
        }
        @Override
        public int getPacketBufferSize() {
            return real.getPacketBufferSize();
        }
        @Override
        public int getApplicationBufferSize() {
            return real.getApplicationBufferSize();
        }
        @Override
        public javax.net.ssl.SSLSessionContext getSessionContext() {
            throw new UnsupportedOperationException();
        }
        @Override
        public void putValue(String name, Object value) {
            throw new UnsupportedOperationException();
        }
        @Override
        public Object getValue(String name) {
            throw new UnsupportedOperationException();
        }
        @Override
        public void removeValue(String name) {
            throw new UnsupportedOperationException();
        }
        @Override
        public String[] getValueNames() {
            throw new UnsupportedOperationException();
        }
        @Override
        public java.security.cert.Certificate[] getPeerCertificates() {
            throw new UnsupportedOperationException();
        }
        @Override
        public java.security.cert.Certificate[] getLocalCertificates() {
            throw new UnsupportedOperationException();
        }
        @Override
        public java.security.Principal getPeerPrincipal() {
            throw new UnsupportedOperationException();
        }
        @Override
        public java.security.Principal getLocalPrincipal() {
            throw new UnsupportedOperationException();
        }
    }

    /** One request through a program's own socket, and what was asked of it. */
    static void own(String server, String listed, String says, boolean shaken)
            throws IOException {
        own(server, listed, says, shaken, null);
    }

    /** A row with an answer of this library's own is checked against it and not printed. */
    static void own(String server, String listed, String says, boolean shaken, String ours)
            throws IOException {
        if (listed == null) {
            System.clearProperty("https.protocols");
        } else {
            System.setProperty("https.protocols", listed);
        }
        Own[] made = new Own[1];
        Wrapping factory = new Wrapping(shaken ? "shaken" : "plain") {
            @Override
            public Socket createSocket(Socket socket, String host, int port, boolean autoClose)
                    throws IOException {
                made[0] = new Own(
                        (SSLSocket) super.createSocket(socket, host, port, autoClose), says);
                return made[0];
            }
        };
        factory.quiet = true;
        HttpsURLConnection connection = open(url(server, "/once"));
        connection.setSSLSocketFactory(factory);
        connection.setHostnameVerifier((host, session) -> true);
        String outcome;
        try {
            outcome = read(connection);
        } catch (RuntimeException thrown) {
            outcome = kind(thrown) + " of " + kind(thrown.getCause()) + " "
                    + thrown.getCause().getMessage();
        } catch (AssertionError thrown) {
            outcome = "error " + thrown.getMessage();
        }
        String row = "own " + server + " '" + listed + "' " + says + (shaken ? " shaken" : "");
        if (ours == null) {
            System.out.println(row + ": " + outcome + (made[0] == null ? "" : made[0].calls));
        } else if (COMPILED && !outcome.equals(ours)) {
            throw new AssertionError(row + ": " + outcome);
        }
    }

    /**
     * What a program's own socket is told of {@code https.protocols}. The rows with an answer of
     * their own are this library's: TLS 1.2 only where listed, and no other name than these two.
     * With no list, nobody asks the session for its protocol.
     */
    static void ownSockets() throws IOException {
        for (String listed : new String[] {null, "TLSv1.2", "TLSv1.3", "TLSv1.2,TLSv1.3",
                "TLSv1.3,TLSv1.2", "TLSv1.2, TLSv1.3", " TLSv1.2", "TLSv1.2,", ",TLSv1.2",
                "TLSv1.2,,TLSv1.3", ",", "", "bogus", "TLSv1.1", "TLSv1.1,TLSv1.3"}) {
            own("good", listed, "passes", false);
            own("tls13", listed, "ignores", false);
        }
        for (String says : new String[] {"iae", "ise", "uoe", "error"}) {
            own("good", "TLSv1.3", says, false);
        }
        own("tls12", "TLSv1.2", "ignores", false);
        own("tls12", null, "ignores", false);
        own("good", null, "protocol NONE", false, "200 ok good");
        // A socket that had finished is refused a second handshake, and one with no session
        // cannot show its protocol.
        own("good", "TLSv1.3", "passes", true, "SSLException");
        own("good", "TLSv1.3", "no session", false, "SSLException");
        own("tls12", "TLSv1.3", "ignores", false, "SSLHandshakeException");
        own("tls12", "TLSv1.1", "ignores", false, "SSLHandshakeException");
        for (String says : new String[] {"protocol TLSv1.2", "protocol TLSv1.1", "protocol NONE",
                "protocol null", "protocol other"}) {
            own("good", "TLSv1.3", says, false, "SSLHandshakeException");
        }
        narrowed(false);
        narrowed(true);
        System.clearProperty("https.protocols");
        forget();
    }

    /** The properties that limit what {@code HttpsURLConnection} offers. */
    static void settings() {
        for (String listed : new String[] {"TLSv1.2", "TLSv1.3", "TLSv1.1", "bogus",
                "TLSv1.2, TLSv1.3", ""}) {
            System.setProperty("https.protocols", listed);
            String outcome;
            try {
                outcome = read(url("tls12", "/once"));
            } catch (RuntimeException thrown) {
                outcome = kind(thrown) + " " + thrown.getCause().getMessage();
            }
            System.out.println("https.protocols=" + listed + ": " + outcome);
            if (listed.equals("TLSv1.1")) {
                try {
                    open(url("tls12", "/once")).connect();
                } catch (IOException thrown) {
                    System.out.println(thrown.getMessage());
                }
            }
        }
        System.clearProperty("https.protocols");
        forget();
    }

    public static void main(String[] args) throws Exception {
        show("pooled", read(url("good", "/ok")));
        show("name matches", with(url("other", "/once"), saying(false)));
        show("accepted", with(url("wrongname", "/once"), saying(true)));
        show("refused", with(url("wrongname", "/once"), saying(false)));
        show("default still refuses", read(url("wrongname", "/once")));
        show("unknown root", with(url("unknown", "/once"), saying(true)));
        show("expired", with(url("expired", "/once"), saying(true)));
        show("throws", with(url("wrongname", "/once"), (host, session) -> {
            throw new IllegalStateException("mine");
        }));
        show("slow", with(url("wrongname", "/once"), (host, session) -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException impossible) {
                throw new AssertionError(impossible);
            }
            return true;
        }));
        // An address is matched as an address, so the verifier is not asked about this one.
        HttpsURLConnection named = open("https://127.0.0.1:" + port("good") + "/once");
        named.setHostnameVerifier(saying(false));
        show("address matches", read(named));
        HttpsURLConnection address = open("https://127.0.0.1:" + port("wrongname") + "/once");
        address.setHostnameVerifier(saying(true));
        show("address", read(address));

        HostnameVerifier ordinary = HttpsURLConnection.getDefaultHostnameVerifier();
        HttpsURLConnection connection = open(url("wrongname", "/once"));
        System.out.println((connection.getHostnameVerifier() == ordinary) + " "
                + (connection.getSSLSocketFactory()
                        == HttpsURLConnection.getDefaultSSLSocketFactory()));
        HttpsURLConnection.setDefaultHostnameVerifier(saying(true));
        show("kept the old default", read(connection));
        show("new default", read(url("wrongname", "/once")));
        HttpsURLConnection.setDefaultHostnameVerifier(ordinary);
        show("default back", read(url("wrongname", "/once")));

        for (String kind : new String[] {"wrapping", "plain", "throws"}) {
            for (String peer : new String[] {"good", "wrongname", "unknown"}) {
                show(kind + " " + peer, made(url(peer, "/once"), kind, null, null));
            }
        }
        show("shaken good", made(url("good", "/once"), "shaken", null, null));
        show("shaken unknown", made(url("unknown", "/once"), "shaken", null, null));
        show("shaken and verifier", made(url("good", "/once"), "shaken", saying(false), null));
        show("factory and verifier", made(url("wrongname", "/once"), "wrapping", saying(true), null));
        show("factory and refusal", made(url("wrongname", "/once"), "plain", saying(false), null));
        show("factory and tunnel", made(url("good", "/ok"), "wrapping", null, "proxy"));
        show("factory, tunnel, wrong name",
                made(url("wrongname", "/once"), "wrapping", null, "proxy"));
        show("after factories", read(url("wrongname", "/once")));
        show("still pooled", read(url("good", "/ok")));
        HttpsURLConnection.setDefaultSSLSocketFactory(new Wrapping("plain"));
        show("default factory", read(url("good", "/ok")));
        HttpsURLConnection.setDefaultSSLSocketFactory(
                (SSLSocketFactory) SSLSocketFactory.getDefault());
        settings();
        versions();
        ownSockets();
        for (Runnable missing : new Runnable[] {
                () -> connection.setSSLSocketFactory(null),
                () -> connection.setHostnameVerifier(null),
                () -> HttpsURLConnection.setDefaultSSLSocketFactory(null),
                () -> HttpsURLConnection.setDefaultHostnameVerifier(null)}) {
            try {
                missing.run();
            } catch (IllegalArgumentException thrown) {
                System.out.println("refused null");
            }
        }
    }
}

/**
 * What an answer, a kept connection and a factory's socket have to be before their bytes count.
 * These are this library's rules, so nothing is compared.
 */
class HttpsRules extends HttpsPeers {
    static HttpClient.Builder builder() {
        return HttpsRequests.builder();
    }

    /** What follows a proxy's 200 before the handshake is nobody's answer. */
    static void early() throws Exception {
        // Short: these limits can be what ends the case.
        HttpClient early = HttpClient.newBuilder().proxy(through("proxy_early")).build();
        String sent = send(early,
                request(url("good", "/ok")).timeout(Duration.ofSeconds(5)).build());
        var connection = (HttpsURLConnection) java.net.URI.create(url("good", "/ok")).toURL()
                .openConnection(proxy("proxy_early"));
        connection.setReadTimeout(5_000);
        String opened;
        try {
            opened = connection.getResponseCode() + "";
            opened += new String(connection.getInputStream().readAllBytes());
        } catch (IOException thrown) {
            opened = kind(thrown);
        }
        // Refused at once, not at a time limit.
        String refused = "java.io.IOException";
        if (!sent.equals(refused) || !opened.equals(refused)) {
            throw new AssertionError("early bytes: " + sent + ", " + opened);
        }
        saw();
    }

    static void endings() {
        // Only a close_notify says that a body which ends with its connection is whole.
        for (String outcome : new String[] {
                get(builder().build(), url("good", "/close?whole-reset")),
                read(url("good", "/close?whole-reset")),
                read(url("good", "/cut-head?reset")),
                read(url("good", "/cut-head?notify"))}) {
            if (outcome.startsWith("200")) {
                throw new AssertionError("a cut answer was taken as whole: " + outcome);
            }
        }
        forget();
    }

    /** A connection given up where there is room to send ends with a close_notify. */
    static void goodbyes() {
        String sent = get(builder().build(), url("good", "/goodbye")) + ", " + ended();
        String opened = read(url("good", "/goodbye")) + ", " + ended();
        String told = "200 bye, close_notify";
        if (!sent.equals(told) || !opened.equals(told)) {
            throw new AssertionError("goodbye: " + sent + "; " + opened);
        }
        forget();
    }

    /** What follows an answer is no answer to the next request, however it arrived. */
    static void extra() {
        for (String path : new String[] {"/extra?records", "/extra?packets", "/extra?split"}) {
            HttpClient client = builder().build();
            String sent = get(client, url("good", path));
            pause();
            String next = get(client, url("good", "/ok"));
            String opened = read(url("good", path));
            pause();
            String after = read(url("good", "/ok"));
            for (String outcome : new String[] {sent, opened}) {
                String whole = path.endsWith("split") ? "200 " + "r".repeat(20000) : "200 real";
                if (!outcome.equals(whole)) {
                    throw new AssertionError(path + ": " + outcome);
                }
            }
            for (String outcome : new String[] {next, after}) {
                if (!outcome.equals("200 ok good")) {
                    throw new AssertionError(path + ", next: " + outcome);
                }
            }
            forget();
        }
    }

    static void pause() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** An error of TLS that is no end of the stream ends the request: one connection sees it. */
    static void broken() {
        forget();
        String sent = get(builder().build(), url("good", "/garbled"));
        String seen = saw();
        String opened = read(url("good", "/garbled"));
        seen += saw();
        if (!sent.equals("SSLException") || !opened.equals("SSLException")
                || seen.split("GET /garbled", -1).length != 3) {
            throw new AssertionError(sent + ", " + opened + "\n" + seen);
        }
        // The peer may still have something to write down.
        pause();
        forget();
    }

    /**
     * A connection one request's verifier or factory accepted is not handed to a request that
     * checks otherwise.
     */
    static void keptConnections() throws IOException {
        HttpsURLConnection accepting = open(url("wrongname", "/ok"));
        accepting.setHostnameVerifier((host, session) -> true);
        String accepted = read(accepting);
        HttpsURLConnection refusing = open(url("wrongname", "/ok"));
        refusing.setHostnameVerifier((host, session) -> false);
        String refused = read(refusing);
        String ordinary = read(url("wrongname", "/ok"));
        if (!accepted.startsWith("200") || refused.startsWith("200")
                || ordinary.startsWith("200")) {
            throw new AssertionError("a kept connection passed by a check: " + accepted + " "
                    + refused + " " + ordinary);
        }
        forget();
    }

    static void suites() {
        // Suites cannot be chosen here, so a list of them ends the request instead.
        System.setProperty("https.cipherSuites", "TLS_AES_256_GCM_SHA384");
        forget();
        String outcome = read(url("good", "/once"));
        if (!outcome.equals("SSLException")) {
            throw new AssertionError(outcome);
        }
        System.clearProperty("https.cipherSuites");
        forget();
    }

    /** The name is checked also where the factory's socket has already shaken hands. */
    static void shaken() throws IOException {
        var factory = new HttpsVerifiers.Wrapping("shaken");
        factory.quiet = true;
        HttpsURLConnection connection = open(url("wrongname", "/once"));
        connection.setSSLSocketFactory(factory);
        String outcome = read(connection);
        if (outcome.startsWith("200")) {
            throw new AssertionError("a wrong name was accepted");
        }
        forget();
    }

    /** A selector's list ends with a disconnect and with a server that was refused. */
    static void nextEntries() throws Exception {
        ProxySelector before = ProxySelector.getDefault();
        boolean[] asked = new boolean[1];
        int[] failures = new int[1];
        List<Proxy> proxies = new ArrayList<>();
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                asked[0] |= uri.getScheme().equals("https");
                return uri.getScheme().equals("https") ? proxies : List.of(Proxy.NO_PROXY);
            }

            @Override
            public void connectFailed(URI uri, SocketAddress address, IOException failure) {
                failures[0]++;
            }
        });
        proxies.add(HttpsSocks.socks("mute"));
        proxies.add(Proxy.NO_PROXY);
        var waiting = (HttpsURLConnection) URI.create(url("good", "/once")).toURL()
                .openConnection();
        waiting.setConnectTimeout(20_000);
        String[] outcome = new String[1];
        Thread reader = new Thread(() -> outcome[0] = read(waiting));
        reader.start();
        while (!asked[0]) {
            pause();
        }
        pause();
        waiting.disconnect();
        reader.join();
        String seen = saw();
        if (outcome[0].startsWith("200") || failures[0] != 0 || !seen.isBlank()
                && !seen.equals("    nothing\n")) {
            throw new AssertionError("disconnected: " + outcome[0] + ", " + failures[0] + "\n"
                    + seen);
        }

        proxies.clear();
        proxies.add(Proxy.NO_PROXY);
        proxies.add(HttpsSocks.socks("socks"));
        var factory = new HttpsVerifiers.Wrapping("shaken");
        factory.quiet = true;
        var refused = (HttpsURLConnection) URI.create(url("wrongname", "/once")).toURL()
                .openConnection();
        refused.setSSLSocketFactory(factory);
        outcome[0] = read(refused);
        seen = saw();
        if (!outcome[0].startsWith("SSL") || seen.contains("socks")) {
            throw new AssertionError("refused: " + outcome[0] + "\n" + seen);
        }

        // Neither is the next entry tried after a time limit while hands are shaken.
        for (boolean own : new boolean[] {false, true}) {
            var silent = (HttpsURLConnection) URI.create(url("mute", "/once")).toURL()
                    .openConnection();
            silent.setReadTimeout(500);
            if (own) {
                var real = new HttpsVerifiers.Wrapping("real");
                real.quiet = true;
                silent.setSSLSocketFactory(real);
            }
            String answer;
            try {
                answer = "" + silent.getResponseCode();
            } catch (IOException thrown) {
                answer = kind(thrown);
            }
            seen = saw();
            if (!answer.equals("java.net.SocketTimeoutException") || seen.contains("socks")) {
                throw new AssertionError("silent: " + answer + "\n" + seen);
            }
        }

        // A plain TLS socket behind a proxy checks the name as every other does.
        ProxySelector.setDefault(HttpsSocks.selecting("socket", HttpsSocks.socks("socks")));
        outcome[0] = HttpsSocks.socket("wrongname");
        seen = saw();
        ProxySelector.setDefault(before);
        if (!outcome[0].startsWith("SSL") || !seen.contains("socks")) {
            throw new AssertionError("a socket: " + outcome[0] + "\n" + seen);
        }
    }

    public static void main(String[] args) throws Exception {
        if (!COMPILED) {
            return;
        }
        early();
        endings();
        goodbyes();
        extra();
        broken();
        keptConnections();
        suites();
        shaken();
        nextEntries();
        unknownRootRefused();
    }
}

/** Time limits and ending a request in each phase, and a tunnel that wants a login. */
class HttpsPhases extends HttpsPeers {
    static HttpsURLConnection via(String url, String proxy) throws IOException {
        return (HttpsURLConnection) URI.create(url).toURL().openConnection(proxy(proxy));
    }

    static void limits() throws Exception {
        Duration shortly = Duration.ofMillis(400);
        HttpClient connecting = HttpClient.newBuilder().connectTimeout(shortly).build();
        System.out.println("handshake, connect limit: " + get(connecting, url("mute", "/")));
        System.out.println("handshake, request limit: " + send(HttpClient.newHttpClient(),
                request(url("mute", "/")).timeout(shortly).build()));
        HttpClient waiting = HttpClient.newBuilder().proxy(through("proxy_mute"))
                .connectTimeout(shortly).build();
        // Short: this limit, too, can be what ends the case.
        System.out.println("tunnel, connect limit: " + send(waiting,
                request(url("good", "/")).timeout(Duration.ofSeconds(5)).build()));
        System.out.println("tunnel, request limit: " + send(
                HttpClient.newBuilder().proxy(through("proxy_mute")).build(),
                request(url("good", "/")).timeout(shortly).build()));
        System.out.println("answer: " + send(HttpClient.newHttpClient(),
                request(url("good", "/silent")).timeout(Duration.ofSeconds(2)).build()));
        for (var connection : new HttpsURLConnection[] {open(url("mute", "/")),
                via(url("good", "/"), "proxy_mute"), open(url("good", "/silent"))}) {
            connection.setReadTimeout(700);
            try {
                connection.getResponseCode();
            } catch (IOException thrown) {
                System.out.println("read limit: " + kind(thrown) + " " + thrown.getMessage());
            }
        }
        saw();
    }

    static void ending() throws Exception {
        // In the handshake, in the tunnel, and on a connection that waits for its answer.
        for (String phase : new String[] {"mute", "proxy_mute", "silent"}) {
            var builder = HttpClient.newBuilder();
            if (phase.equals("proxy_mute")) {
                builder.proxy(through(phase));
            }
            var request = request(phase.equals("mute") ? url("mute", "/")
                    : url("good", phase.equals("silent") ? "/silent" : "/")).build();
            HttpClient client = builder.build();
            var shut = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
            Thread.sleep(300);
            client.shutdownNow();
            try {
                shut.get();
            } catch (ExecutionException thrown) {
                System.out.println("shutdownNow: " + thrown.getCause().getMessage());
            }
            System.out.println(client.awaitTermination(Duration.ofSeconds(60)));
            HttpClient other = builder.build();
            var cancelled = other.sendAsync(request, HttpResponse.BodyHandlers.ofString());
            Thread.sleep(300);
            System.out.println("cancel: " + cancelled.cancel(true) + " " + cancelled.isDone());
            other.close();
            System.out.println("closed " + other.isTerminated());
        }
        for (var connection : new HttpsURLConnection[] {open(url("mute", "/")),
                via(url("good", "/"), "proxy_mute"), open(url("good", "/silent"))}) {
            Thread ender = Thread.ofVirtual().start(() -> {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException impossible) {
                    throw new AssertionError(impossible);
                }
                connection.disconnect();
            });
            connection.setReadTimeout(60_000);
            try {
                connection.getResponseCode();
            } catch (IOException thrown) {
                // Which exception a cut handshake gives depends on where it was cut.
                System.out.println("disconnect: failed");
            }
            ender.join();
        }
        saw();
    }

    static void tunnels() throws Exception {
        String[] password = {"pass"};
        Authenticator authenticator = new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                System.out.println("  asked " + getRequestorType() + " " + getRequestingProtocol()
                        + " " + getRequestingHost() + " "
                        + (getRequestingPort() == port("proxy_login")) + " "
                        + getRequestingURL().getProtocol() + " " + getRequestingScheme());
                return new PasswordAuthentication("proxy", password[0].toCharArray());
            }
        };
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .authenticator(authenticator).proxy(through("proxy_login")).build();
        show("login", get(client, url("good", "/ok")));
        show("login, another target", get(client, url("other", "/ok")));
        Authenticator.setDefault(authenticator);
        var connection = via(url("good", "/ok"), "proxy_login");
        show("url login", read(connection));
        show("url login again", read(via(url("other", "/ok"), "proxy_login")));
        Authenticator.setDefault(null);
        var without = via(url("tls12", "/ok"), "proxy_login");
        show("url known login", read(without));
        password[0] = "wrong";
        String refused = get(HttpClient.newBuilder().authenticator(authenticator)
                .proxy(through("proxy_login")).build(), url("good", "/ok"));
        System.out.println("wrong password: " + refused.startsWith("200"));
        saw();
        show("no authenticator", get(HttpClient.newBuilder().proxy(through("proxy_login")).build(),
                url("good", "/ok")));
        var bare = HttpClient.newBuilder().proxy(through("proxy_login")).build().send(
                request(url("good", "/ok")).build(), HttpResponse.BodyHandlers.ofString());
        System.out.println(bare.statusCode() + " " + bare.body() + " "
                + bare.sslSession().isPresent() + " "
                + bare.headers().firstValue("proxy-authenticate").orElse("none"));
        saw();
    }

    public static void main(String[] args) throws Exception {
        // Set before either library looks: Basic for tunnels is off otherwise.
        System.setProperty("jdk.http.auth.tunneling.disabledSchemes", "");
        tunnels();
        limits();
        ending();
    }
}

/**
 * A list of protocols narrows what {@code openssl.cnf} leaves and never widens it. The argument is
 * the version that the configuration in force leaves out; the JVM reads no such file.
 */
class HttpsFloor extends HttpsPeers {
    public static void main(String[] args) throws Exception {
        for (String version : new String[] {"TLSv1.2", "TLSv1.3"}) {
            SSLParameters parameters = new SSLParameters();
            parameters.setProtocols(new String[] {version});
            HttpClient client = HttpClient.newBuilder().sslParameters(parameters).build();
            System.setProperty("https.protocols", version);
            String sent = get(client, url("good", "/once"));
            String opened = read(url("good", "/once"));
            boolean left = !version.equals(args[0]);
            if (COMPILED && (sent.startsWith("200") != left || opened.startsWith("200") != left)) {
                throw new AssertionError(version + ": " + sent + ", " + opened);
            }
            System.out.println(version);
        }
    }
}

/**
 * A verifier, a factory and an {@code Authenticator} that ask their own connection for something
 * while it is made: on the first connect and on each way it is made again. They get an exception,
 * and no byte goes out that TLS has not checked. That is this library's rule, so nothing is
 * compared.
 */
class HttpsCallbacks extends HttpsPeers {
    static HttpsURLConnection connection;
    static int made;
    static int runs;
    static String heard;

    /** Runs as the connection with this number is being made. */
    static Runnable during(int number, String asks) {
        return () -> {
            if (++made != number) {
                return;
            }
            try {
                heard = switch (asks) {
                    case "code" -> "code " + connection.getResponseCode();
                    case "field" -> String.valueOf(connection.getHeaderField("content-length"));
                    case "connect" -> {
                        connection.connect();
                        yield "connected";
                    }
                    case "output" -> "stream " + connection.getOutputStream();
                    default -> connection.getCipherSuite();
                };
            } catch (IOException | IllegalStateException thrown) {
                heard = thrown.getMessage();
            }
        };
    }

    static void run(String who, String when, String asks) throws IOException {
        String path = switch (when) {
            case "redirect" -> "/redirect?302,https://localhost:~to~/once";
            // A directory of its own, so that no login is known for it yet.
            case "login" -> "/" + ++runs + "/login-close";
            case "reset" -> "/drop-once";
            default -> "/once";
        };
        boolean verifier = who.equals("verifier");
        String peer = verifier ? "tapped_wrong" : "tapped";
        String url = "https://localhost:" + port(who.equals("authenticator") ? "good" : peer)
                + path.replace("~to~", "" + port(who.equals("authenticator") ? "other" : peer));
        String proxy = who.equals("factory") ? "proxy"
                : who.equals("authenticator") ? "proxy_late" : null;
        connection = proxy == null ? open(url) : (HttpsURLConnection) URI.create(url).toURL()
                .openConnection(proxy(proxy));
        made = 0;
        heard = "not asked";
        // The authenticator is asked for the second tunnel first, where there is one.
        int number = when.equals("first") || who.equals("authenticator") ? 1 : 2;
        Runnable hook = during(number, asks);
        if (verifier) {
            connection.setHostnameVerifier((host, session) -> {
                hook.run();
                return true;
            });
        }
        if (who.equals("factory")) {
            var factory = new HttpsVerifiers.Wrapping("wrapping");
            factory.hook = hook;
            factory.quiet = true;
            connection.setSSLSocketFactory(factory);
        }
        Authenticator.setDefault(new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                if (getRequestorType() == RequestorType.PROXY) {
                    hook.run();
                    return new PasswordAuthentication("proxy", "pass".toCharArray());
                }
                return new PasswordAuthentication("user", "secret".toCharArray());
            }
        });
        connection.setRequestProperty("Cookie", "secret=1");
        connection.setDoOutput(asks.equals("output"));
        String outcome = read(connection);
        String seen = saw();
        String wanted = switch (asks) {
            case "field" -> "null";
            case "cipher" -> "connection not yet open";
            default -> "The connection is still being made";
        };
        // Where a redirect or a failure brings no authenticator up again, it is not asked.
        boolean asked = !heard.equals("not asked");
        if (!outcome.startsWith("200") || asked && !heard.equals(wanted)
                || !asked && !who.equals("authenticator") || seen.contains("in the clear")) {
            throw new AssertionError(who + " " + when + " " + asks + ": " + outcome + ", " + heard
                    + "\n" + seen);
        }
    }

    public static void main(String[] args) throws IOException {
        System.setProperty("jdk.http.auth.tunneling.disabledSchemes", "");
        if (!COMPILED) {
            return;
        }
        for (String who : new String[] {"verifier", "factory", "authenticator"}) {
            for (String when : new String[] {"first", "redirect", "login", "reset"}) {
                for (String asks : new String[] {"code", "field", "connect", "output", "cipher"}) {
                    // A request with a body is not sent again after a reset.
                    if (!(asks.equals("output") && when.equals("reset"))) {
                        run(who, when, asks);
                    }
                }
            }
        }
        unknownRootRefused();
    }
}

/**
 * What a kept connection is for, and which checks and logins cross from one address to another.
 * Asserted on the compiled program alone, by what the peers saw; nothing is compared.
 */
class HttpsKept extends HttpsPeers {
    static int asked;
    static boolean tunnelled;

    static void require(boolean holds, String what) {
        if (!holds) {
            throw new AssertionError(what);
        }
    }

    static int count(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    static HttpsURLConnection tunnel(String url) throws IOException {
        return (HttpsURLConnection) URI.create(url).toURL().openConnection(proxy("proxy"));
    }

    static void factories() throws IOException {
        HostnameVerifier verifier = (host, session) -> true;
        for (boolean own : new boolean[] {true, false}) {
            HttpsURLConnection connection = tunnel(url("good", "/ok"));
            connection.setHostnameVerifier(verifier);
            if (own) {
                var factory = new HttpsVerifiers.Wrapping("wrapping");
                factory.quiet = true;
                connection.setSSLSocketFactory(factory);
            }
            require(read(connection).equals("200 ok good"), "factory " + own);
        }
        String seen = saw();
        require(count(seen, "CONNECT") == 2, "a factory's connection was handed on\n" + seen);
    }

    static void sessions() throws IOException {
        HttpsURLConnection connection = open(url("good",
                "/redirect?302,https://localhost:" + port("wrongname") + "/ok"));
        require(read(connection).equals("SSLHandshakeException"), "the redirect's target");
        for (Runnable question : new Runnable[] {
                () -> connection.getCipherSuite(), () -> connection.getSSLSession()}) {
            try {
                question.run();
                throw new AssertionError("the session of the server before");
            } catch (IllegalStateException none) {
                require(none.getMessage().equals("connection not yet open"), none.getMessage());
            }
        }
        forget();
    }

    static void protocols() {
        for (String listed : new String[] {null, "TLSv1.2", "TLSv1.3", "TLSv1.2"}) {
            if (listed != null) {
                System.setProperty("https.protocols", listed);
            }
            require(read(url("good", "/ok")).equals("200 ok good"), "protocols " + listed);
        }
        System.clearProperty("https.protocols");
        String seen = saw();
        require(count(seen, ".1 GET") == 3 && count(seen, ".2 GET") == 1,
                "one connection for each list\n" + seen);
    }

    /** One client, and one address over both schemes and both ways there. */
    static void keys() throws IOException {
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .proxy(new ProxySelector() {
                    @Override
                    public List<Proxy> select(URI uri) {
                        return List.of(tunnelled ? proxy("proxy") : Proxy.NO_PROXY);
                    }

                    @Override
                    public void connectFailed(URI uri, SocketAddress at, IOException failed) {
                    }
                }).build();
        String at = "://localhost:" + port("both") + "/ok";
        for (String scheme : new String[] {"http", "https", "http"}) {
            require(get(client, scheme + at).equals("200 ok both"), "client " + scheme);
        }
        String seen = saw();
        require(count(seen, ".1 GET") == 2 && count(seen, ".2 GET") == 1,
                "a connection for each scheme\n" + seen);
        for (String scheme : new String[] {"http", "https", "http"}) {
            var connection = (HttpURLConnection) URI.create(scheme + at).toURL()
                    .openConnection(Proxy.NO_PROXY);
            require(read(connection).equals("200 ok both"), "url " + scheme);
        }
        forget();
        for (boolean way : new boolean[] {false, true, false}) {
            tunnelled = way;
            require(get(client, url("other", "/ok")).equals("200 ok other"), "tunnel " + way);
        }
        seen = saw();
        require(count(seen, "CONNECT") == 1 && count(seen, ".2 GET") == 1,
                "a connection for each way there\n" + seen);
        for (boolean way : new boolean[] {false, true, false}) {
            HttpsURLConnection connection = way ? tunnel(url("tls13", "/ok"))
                    : open(url("tls13", "/ok"));
            require(read(connection).equals("200 ok tls13"), "url tunnel " + way);
        }
        seen = saw();
        require(count(seen, "CONNECT") == 1, "url, a connection for each way there\n" + seen);
    }

    /** The number of the connection that a line of the log is of. */
    static String connection(String line) {
        return line.substring(line.indexOf('#'), line.indexOf('.'));
    }

    /** A redirect between the schemes leaves the origin, on the same host and port too. */
    static void origins() throws IOException {
        // A connection kept for one scheme is not taken for the other.
        forget();
        for (String scheme : new String[] {"http", "https"}) {
            var url = URI.create(scheme + "://localhost:" + port("both") + "/ok").toURL();
            require(read((HttpURLConnection) url.openConnection(Proxy.NO_PROXY))
                    .equals("200 ok both"), "over " + scheme);
        }
        String kept = saw();
        String[] lines = kept.strip().split("\\s*\n\\s*");
        require(lines.length == 2 && !connection(lines[0]).equals(connection(lines[1])),
                "one connection for two schemes\n" + kept);
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.ALWAYS).build();
        for (String from : new String[] {"http", "https"}) {
            String to = from.equals("http") ? "https" : "http";
            String at = "://localhost:" + port("both");
            require(send(client, request(from + at + "/redirect?302," + to + at + "/ok")
                    .header("Authorization", "Basic c2VjcmV0").build()).equals("200 ok both"),
                    "redirect from " + from);
            String seen = saw();
            require(count(seen, "authorization=") == 1, "sent across schemes\n" + seen);
        }
    }

    /** A server's 407 is its answer: no login for a proxy goes to it. */
    static void proxyChallenges() throws IOException {
        Authenticator authenticator = new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                asked++;
                return new PasswordAuthentication("proxy", "pass".toCharArray());
            }
        };
        for (boolean way : new boolean[] {false, true}) {
            var builder = HttpClient.newBuilder().authenticator(authenticator);
            if (way) {
                builder.proxy(through("proxy"));
            }
            String sent = get(builder.build(), url("good", "/proxy407"));
            Authenticator.setDefault(authenticator);
            String opened = read(way ? tunnel(url("good", "/proxy407"))
                    : open(url("good", "/proxy407")));
            Authenticator.setDefault(null);
            String seen = saw();
            require(sent.equals("407 who") && opened.equals("407") && asked == 0
                    && !seen.contains("proxy-authorization")
                    && count(seen, "GET /proxy407") == 2,
                    way + ": " + sent + ", " + opened + ", asked " + asked + "\n" + seen);
        }
    }

    /** The program's own login goes to the first proxy, and never through a tunnel. */
    static void ownProxyLogin() throws IOException {
        System.setProperty("jdk.http.auth.tunneling.disabledSchemes", "");
        String login = "Basic cHJveHk6cGFzcw==";
        forget();
        HttpsURLConnection first = (HttpsURLConnection) URI.create(url("good", "/ok")).toURL()
                .openConnection(proxy("proxy_login"));
        first.setRequestProperty("Proxy-Authorization", login);
        require(read(first).equals("200 ok good"), "a login of the program's own");
        HttpsURLConnection added = tunnel(url("good", "/ok"));
        added.addRequestProperty("Proxy-Authorization", login);
        require(read(added).equals("200 ok good"), "an added login");
        String seen = saw();
        for (String line : seen.split("\n")) {
            require(line.contains("CONNECT") || !line.contains("proxy-authorization"),
                    "the server got the proxy's login\n" + seen);
        }
        require(count(seen, "proxy-authorization") == 1 && count(seen, "GET /ok") == 2, seen);
        ProxySelector before = ProxySelector.getDefault();
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                return List.of(proxy(uri.getPort() == port("good") ? "proxy" : "proxy_login"));
            }

            @Override
            public void connectFailed(URI uri, SocketAddress at, IOException failed) {
            }
        });
        var moved = (HttpsURLConnection) URI.create(url("good",
                "/redirect?302," + url("other", "/ok"))).toURL().openConnection();
        moved.setRequestProperty("Proxy-Authorization", login);
        String outcome = read(moved);
        ProxySelector.setDefault(before);
        System.clearProperty("jdk.http.auth.tunneling.disabledSchemes");
        seen = saw();
        require(outcome.equals("407") && count(seen, "proxy-authorization") == 1
                && count(seen, "CONNECT") == 2, "a second proxy: " + outcome + "\n" + seen);
    }

    /** A tunnel is under the account that opened it, and not for another one's requests. */
    static void accounts() throws IOException {
        HttpClient client = HttpClient.newBuilder().proxy(through("proxy")).build();
        for (boolean way : new boolean[] {false, true}) {
            for (String login : new String[] {"Bearer one", "Bearer two", "Bearer one"}) {
                String url = url(way ? "tls12" : "other", "/ok");
                String outcome;
                if (way) {
                    outcome = send(client, request(url).header("Proxy-Authorization", login)
                            .build());
                } else {
                    HttpsURLConnection connection = tunnel(url);
                    connection.setRequestProperty("Proxy-Authorization", login);
                    outcome = read(connection);
                }
                require(outcome.startsWith("200 ok"), outcome);
            }
            String seen = saw();
            require(count(seen, "CONNECT") == 2 && count(seen, "=Bearer one") == 1,
                    "a tunnel for each login\n" + seen);
        }
    }

    /** A certificate for {@code w*.example.test} names no host, to a verifier's caller too. */
    static void partialWildcard() throws IOException {
        String url = "https://www.example.test:" + port("partial") + "/ok";
        HttpsURLConnection connection = tunnel(url);
        connection.setHostnameVerifier((host, session) -> {
            asked++;
            return false;
        });
        String judged = read(connection);
        require(judged.equals("java.io.IOException") && asked == 1, judged + ", asked " + asked);
        String plain = read(tunnel(url));
        require(plain.equals("SSLHandshakeException"), plain);
        forget();
    }

    /** A factory's socket that checked another name than the URL's gets no request. */
    static void otherName() throws IOException {
        forget();
        var factory = new HttpsVerifiers.Wrapping("renames");
        factory.quiet = true;
        HttpsURLConnection connection = tunnel(url("wrongname", "/ok"));
        connection.setSSLSocketFactory(factory);
        String outcome = read(connection);
        String seen = saw();
        require(outcome.equals("java.io.IOException") && !seen.contains("GET"),
                "another name: " + outcome + "\n" + seen);
    }

    /** What arrived behind an answer is not the next one, also where that is asked at once. */
    static void strayAtOnce() {
        for (String path : new String[] {"/extra?records", "/extra?packets", "/extra?split"}) {
            HttpClient client = HttpClient.newHttpClient();
            get(client, url("good", path));
            String next = get(client, url("good", "/ok"));
            read(url("good", path));
            String after = read(url("good", "/ok"));
            require(next.equals("200 ok good") && after.equals("200 ok good"),
                    path + " at once: " + next + ", " + after);
        }
        forget();
    }

    /** A server that was reached and refused is not asked for over the next proxy. */
    static void lastWord() throws IOException {
        ProxySelector before = ProxySelector.getDefault();
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                return List.of(Proxy.NO_PROXY, proxy("proxy"));
            }

            @Override
            public void connectFailed(URI uri, SocketAddress address, IOException failed) {
            }
        });
        try {
            for (boolean own : new boolean[] {false, true}) {
                var connection = (HttpsURLConnection) URI.create(url("wrongname", "/ok")).toURL()
                        .openConnection();
                if (own) {
                    var factory = new HttpsVerifiers.Wrapping("wrapping");
                    factory.quiet = true;
                    connection.setSSLSocketFactory(factory);
                }
                String outcome = read(connection);
                String seen = saw();
                require(!outcome.startsWith("200") && !seen.contains("CONNECT"),
                        "after a refusal: " + own + " " + outcome + "\n" + seen);
            }
        } finally {
            ProxySelector.setDefault(before);
        }
    }

    /** Another host on the same port is another origin. */
    static void otherHost() throws IOException {
        forget();
        String port = ":" + port("both");
        var connection = (HttpURLConnection) URI.create("http://localhost" + port
                + "/redirect?302,http://127.0.0.1" + port + "/ok").toURL()
                .openConnection(Proxy.NO_PROXY);
        connection.setRequestProperty("Authorization", "Basic c2VjcmV0");
        connection.setRequestProperty("Cookie", "secret=1");
        String outcome = read(connection);
        String seen = saw();
        require(outcome.equals("200 ok both") && count(seen, "authorization=") == 1
                && count(seen, "cookie=") == 1, "sent to another host: " + outcome + "\n" + seen);
    }

    public static void main(String[] args) throws IOException {
        if (!COMPILED) {
            return;
        }
        factories();
        sessions();
        protocols();
        keys();
        origins();
        proxyChallenges();
        ownProxyLogin();
        accounts();
        partialWildcard();
        otherName();
        strayAtOnce();
        lastWord();
        otherHost();
        unknownRootRefused();
    }
}

/**
 * Basic is off for a proxy that forwards and on for tunnels, and then the other way round: neither
 * setting speaks for the other. Asserted on the compiled program alone.
 */
class HttpsDisabled extends HttpsPeers {
    static final String TUNNELS = "jdk.http.auth.tunneling.disabledSchemes";

    public static void main(String[] args) throws IOException {
        if (!COMPILED) {
            return;
        }
        System.setProperty("jdk.http.auth.proxying.disabledSchemes", "Basic");
        System.setProperty(TUNNELS, "");
        Authenticator authenticator = new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication("proxy", "pass".toCharArray());
            }
        };
        Authenticator.setDefault(authenticator);
        HttpClient client = HttpClient.newBuilder().authenticator(authenticator)
                .proxy(through("proxy_login")).build();
        String plain = "http://localhost:" + port("plain") + "/ok";
        for (String address : new String[] {url("good", "/ok"), plain}) {
            String opened = read((HttpURLConnection) URI.create(address).toURL()
                    .openConnection(proxy("proxy_login")));
            String sent = get(client, address);
            String seen = saw();
            boolean tunnelled = address != plain;
            String wanted = tunnelled ? "200 ok good" : "200 forwarded";
            if (!opened.equals(wanted) || !sent.equals(wanted)
                    || seen.contains("proxy-authorization") != tunnelled) {
                throw new AssertionError(address + ": " + opened + ", " + sent + "\n" + seen);
            }
        }
        System.clearProperty(TUNNELS);
        Authenticator.setDefault(null);
        var blank = (HttpURLConnection) URI.create(url("other", "/ok")).toURL()
                .openConnection(proxy("proxy_login"));
        blank.setRequestProperty("Proxy-Authorization", " Basic cHJveHk6cGFzcw==");
        String refused = read(blank);
        String seen = saw();
        if (!refused.equals("407") || seen.contains("proxy-authorization")) {
            throw new AssertionError("a blank before the scheme: " + refused + "\n" + seen);
        }
        unknownRootRefused();
    }
}

/** TLS over a connection that a SOCKS proxy relays. */
class HttpsSocks extends HttpsPeers {
    static Proxy socks(String name) {
        return new Proxy(Proxy.Type.SOCKS, address(name));
    }

    static HttpsURLConnection over(String proxy, String url) throws IOException {
        return (HttpsURLConnection) URI.create(url).toURL().openConnection(socks(proxy));
    }

    /** Answers with {@code proxies} for one scheme, so also not for the peers' own port. */
    static ProxySelector selecting(String scheme, Proxy... proxies) {
        return new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                return uri.getScheme().equals(scheme) ? List.of(proxies) : List.of(Proxy.NO_PROXY);
            }

            @Override
            public void connectFailed(URI uri, SocketAddress address, IOException failure) {
                boolean refusing = address.equals(address("socks_refuse"));
                System.out.println("  failed " + uri.getScheme() + " " + refusing);
            }
        };
    }

    static String post(HttpsURLConnection connection) {
        try {
            connection.setDoOutput(true);
            try (var body = connection.getOutputStream()) {
                body.write("given".getBytes());
            }
            return read(connection);
        } catch (IOException thrown) {
            return kind(thrown);
        }
    }

    static String socket(String peer) {
        try (Socket socket = SSLSocketFactory.getDefault().createSocket("localhost", port(peer))) {
            ((javax.net.ssl.SSLSocket) socket).startHandshake();
            return "shaken";
        } catch (IOException thrown) {
            return kind(thrown);
        }
    }

    public static void main(String[] args) throws Exception {
        for (int round = 0; round < 2; round++) {
            HttpsURLConnection connection = over("socks", url("good", "/ok"));
            show("get", read(connection) + " " + connection.usingProxy());
        }
        show("post", post(over("socks", url("good", "/echo"))));
        show("directly", read(url("good", "/ok")));
        show("another server", read(over("socks", url("other", "/ok"))));
        for (String peer : new String[] {"wrongname", "unknown", "expired"}) {
            show(peer, read(over("socks", url(peer, "/ok"))));
        }
        show("a name only the proxy knows", read(over("socks",
                url("good", "/ok").replace("localhost", "nowhere.invalid"))));
        show("refused", read(over("socks_refuse", url("good", "/ok"))));

        for (String kind : new String[] {"real", "plain"}) {
            HttpsURLConnection connection = over("socks", url("good", "/ok"));
            connection.setSSLSocketFactory(new HttpsVerifiers.Wrapping(kind));
            show("own factory " + kind, read(connection));
        }

        ProxySelector before = ProxySelector.getDefault();
        ProxySelector.setDefault(selecting("https", socks("socks_refuse"),
                socks("socks")));
        show("selected", read((HttpURLConnection) URI.create(url("tls12", "/ok")).toURL()
                .openConnection()));
        ProxySelector.setDefault(selecting("https", socks("socks_refuse"),
                Proxy.NO_PROXY));
        show("selected, then directly", read((HttpURLConnection) URI
                .create(url("tls13", "/ok")).toURL().openConnection()));
        // The proxy that answered was reached, and the server behind it is refused for good.
        ProxySelector.setDefault(selecting("https", socks("socks"),
                Proxy.NO_PROXY));
        show("selected and refused", read((HttpURLConnection) URI
                .create(url("wrongname", "/ok")).toURL().openConnection()));
        ProxySelector.setDefault(selecting("socket", socks("socks")));
        show("a socket", socket("good"));
        ProxySelector.setDefault(before);
    }
}

/**
 * No {@code TRACE} request carries a credential (RFC 9110, section 9.3.8). This library's own
 * rule: compiled runs only.
 */
class HttpsTrace extends HttpsPeers {
    static final String[] FIELDS = {"Authorization", "Proxy-Authorization", "Cookie", "Cookie2"};
    static int asked;

    static final Authenticator LOGIN = new Authenticator() {
        @Override
        protected PasswordAuthentication getPasswordAuthentication() {
            asked++;
            return new PasswordAuthentication("user", "secret".toCharArray());
        }
    };

    static final CookieHandler JAR = new CookieHandler() {
        @Override
        public Map<String, List<String>> get(URI uri, Map<String, List<String>> fields) {
            return Map.of("Cookie", List.of("stored=1"), "Cookie2", List.of("stored=2"));
        }

        @Override
        public void put(URI uri, Map<String, List<String>> fields) {}
    };

    static String url(boolean secure, String path) {
        return (secure ? "https://localhost:" + port("good")
                : "http://localhost:" + port("plain")) + path;
    }

    /** What the peers got for one request, which must be there. */
    static void judge(String what, String method, boolean credentials) {
        String seen = saw();
        String sent = seen.lines().filter(line -> line.contains(" " + method + " "))
                .reduce("", (all, line) -> all + line.toLowerCase() + "\n");
        boolean any = sent.contains("authorization=") || sent.contains("cookie");
        if (sent.isEmpty() || any != credentials) {
            throw new AssertionError(what + ":\n" + seen);
        }
    }

    static int viaUrl(String method, boolean secure, boolean proxied, String path)
            throws IOException {
        var connection = (HttpURLConnection) URI.create(url(secure, path)).toURL()
                .openConnection(proxied ? proxy("proxy") : Proxy.NO_PROXY);
        connection.setRequestMethod(method);
        for (String field : FIELDS) {
            connection.setRequestProperty(field, "Basic bWluZQ==");
        }
        int status = connection.getResponseCode();
        connection.disconnect();
        return status;
    }

    static int viaClient(String method, boolean secure, boolean proxied, String path)
            throws Exception {
        var builder = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .authenticator(LOGIN).cookieHandler(JAR);
        if (proxied) {
            builder.proxy(through("proxy"));
        }
        var request = request(url(secure, path)).method(method, HttpRequest.BodyPublishers.noBody());
        for (String field : FIELDS) {
            // A program's own login leaves the authenticator out, which the 401 is to meet.
            if (!path.equals("/login")) {
                request.header(field, "Basic bWluZQ==");
            }
        }
        try (var client = builder.build()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.discarding())
                    .statusCode();
        }
    }

    public static void main(String[] args) throws Exception {
        if (!COMPILED) {
            return;
        }
        Authenticator.setDefault(LOGIN);
        CookieHandler.setDefault(JAR);
        forget();
        for (boolean secure : new boolean[] {false, true}) {
            for (boolean proxied : new boolean[] {false, true}) {
                String way = (secure ? "https" : "http") + (proxied ? " by proxy" : "");
                // A GET shows that the fields would go, where a TRACE takes them out.
                for (String method : new String[] {"GET", "TRACE"}) {
                    viaUrl(method, secure, proxied, "/ok");
                    judge("URL " + way, method, method.equals("GET"));
                    viaClient(method, secure, proxied, "/ok");
                    judge("HttpClient " + way, method, method.equals("GET"));
                }
            }
        }
        // A request for a login gets none, and is the answer.
        for (boolean secure : new boolean[] {false, true}) {
            asked = 0;
            int url = viaUrl("TRACE", secure, false, "/login");
            judge("URL 401", "TRACE", false);
            int client = viaClient("TRACE", secure, false, "/login");
            judge("HttpClient 401", "TRACE", false);
            if (url != 401 || client != 401 || asked != 0) {
                throw new AssertionError(url + " " + client + ", asked " + asked);
            }
        }
    }
}

/**
 * A {@code TRACE} request, which gets no login, still counts among an exchange's requests: a
 * tunnel's login past the limit ends it as it ends a {@code GET}. Compiled runs only.
 */
class HttpsTraceCounted extends HttpsPeers {
    public static void main(String[] args) throws Exception {
        if (!COMPILED) {
            return;
        }
        System.setProperty("jdk.httpclient.redirects.retrylimit", "1");
        System.setProperty("jdk.http.auth.tunneling.disabledSchemes", "");
        var login = new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication("proxy", "pass".toCharArray());
            }
        };
        for (String method : new String[] {"GET", "TRACE"}) {
            var builder = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                    .authenticator(login).proxy(through("proxy_login"));
            var request = request("https://localhost:" + port("good") + "/ok")
                    .method(method, HttpRequest.BodyPublishers.noBody()).build();
            try (var client = builder.build()) {
                var answer = client.send(request, HttpResponse.BodyHandlers.discarding());
                throw new AssertionError(method + ": " + answer.statusCode());
            } catch (IOException thrown) {
                if (!thrown.getMessage().equals("Too many retries")) {
                    throw new AssertionError(method, thrown);
                }
            }
        }
    }
}

/**
 * A setting with a line break in it is not sent: no request goes out in whose head it would be.
 * The argument names the setting of the {@code User-Agent} field. Compiled runs only.
 */
class HttpsSettings extends HttpsPeers {
    static void refused(String what, String expected, Callable<?> step) {
        String told;
        try {
            told = "no failure: " + step.call();
        } catch (Exception thrown) {
            told = thrown.getMessage();
        }
        if (!told.equals(expected)) {
            throw new AssertionError(what + ": " + told);
        }
    }

    static HttpURLConnection open(String url, Proxy through) throws IOException {
        return (HttpURLConnection) URI.create(url).toURL().openConnection(through);
    }

    public static void main(String[] args) throws Exception {
        if (!COMPILED) {
            return;
        }
        String setting = args[0];
        System.setProperty(setting, "9\r\nInjected: y");
        String plain = "http://localhost:" + port("plain") + "/ok";
        String secure = "https://localhost:" + port("good") + "/ok";
        String either = "Illegal character in http.agent or java.version";
        forget();
        refused("URL", either, () -> open(plain, Proxy.NO_PROXY).getResponseCode());
        refused("URL by proxy", either, () -> open(plain, proxy("proxy")).getResponseCode());
        refused("URL https", either, () -> open(secure, Proxy.NO_PROXY).getResponseCode());
        refused("URL tunnel", either, () -> open(secure, proxy("proxy")).getResponseCode());
        refused("socket tunnel", "Illegal character in " + setting, () -> {
            try (var socket = new Socket(proxy("proxy"))) {
                socket.connect(new InetSocketAddress("localhost", port("plain")), 10_000);
                return "connected";
            }
        });
        // HttpClient's own field has java.version in it, and not http.agent.
        if (setting.equals("java.version")) {
            refused("HttpClient", "invalid java.version: \"9\r\nInjected: y\"", () -> {
                try (var client = HttpClient.newHttpClient()) {
                    return client.send(request(plain).build(),
                            HttpResponse.BodyHandlers.discarding()).statusCode();
                }
            });
        }
        String seen = saw();
        if (seen.contains(" HTTP/1.1")) {
            throw new AssertionError("sent:\n" + seen);
        }
        // The program's own field stands instead of the setting's.
        var own = open(plain, Proxy.NO_PROXY);
        own.setRequestProperty("User-Agent", "mine");
        if (own.getResponseCode() != 200) {
            throw new AssertionError("own agent: " + own.getResponseCode());
        }

        // SOCKS 4 ends the user id with a NUL, so one inside it is not sent either.
        System.setProperty("socksProxyVersion", "4");
        System.setProperty("user.name", "u\0rest");
        refused("SOCKS 4", "SOCKS V4: illegal character in user.name", () -> {
            var socks = new Proxy(Proxy.Type.SOCKS,
                    new InetSocketAddress("localhost", port("plain")));
            try (var socket = new Socket(socks)) {
                socket.connect(new InetSocketAddress("127.0.0.1", port("plain")), 10_000);
                return "connected";
            }
        });
    }
}

/**
 * A body does not go out after a {@code disconnect} that another thread called while the
 * request's head was built, streamed or kept. This library's own rule: compiled runs only.
 */
class HttpsUploadEnded extends HttpsPeers {
    static HttpURLConnection upload;
    static int calls;

    /** Asked while the head is built. */
    static final CookieHandler DISCONNECTS = new CookieHandler() {
        @Override
        public Map<String, List<String>> get(URI uri, Map<String, List<String>> fields) {
            if (uri.getPath().equals("/echo")) {
                calls++;
                Thread other = new Thread(upload::disconnect);
                other.start();
                try {
                    other.join();
                } catch (InterruptedException thrown) {
                    throw new AssertionError(thrown);
                }
            }
            return Map.of();
        }

        @Override
        public void put(URI uri, Map<String, List<String>> fields) {}
    };

    static String outcome(Callable<?> step) {
        try {
            return "no failure: " + step.call();
        } catch (Exception thrown) {
            return thrown.getClass().getName() + " " + thrown.getMessage();
        }
    }

    /** A body without a streaming mode, whose head is built when the answer is asked for. */
    static void whole(String origin, boolean reused) throws IOException {
        if (reused) {
            read((HttpURLConnection) URI.create(origin + "/ok").toURL().openConnection());
        }
        forget();
        upload = (HttpURLConnection) URI.create(origin + "/echo").toURL().openConnection();
        upload.setDoOutput(true);
        upload.getOutputStream().write(1);
        String asked = outcome(upload::getResponseCode);
        String again = outcome(upload::getResponseCode);
        String output = outcome(upload::getOutputStream);
        String seen = saw();
        String closed = "java.net.SocketException Socket closed";
        if (!asked.equals(closed) || !again.equals(closed) || !output.equals(closed)
                || seen.contains("/echo")) {
            throw new AssertionError(origin + " reused " + reused + ": " + asked + "; " + again
                    + "; " + output + "\n" + seen);
        }
    }

    static void one(String origin, boolean kept, boolean chunked) throws IOException {
        if (kept) {
            read((HttpURLConnection) URI.create(origin + "/ok").toURL().openConnection());
        }
        forget();
        upload = (HttpURLConnection) URI.create(origin + "/echo").toURL().openConnection();
        upload.setDoOutput(true);
        if (chunked) {
            upload.setChunkedStreamingMode(64);
        } else {
            upload.setFixedLengthStreamingMode(6);
        }
        String started = outcome(upload::getOutputStream);
        String later = outcome(upload::getResponseCode);
        String again = outcome(upload::getOutputStream);
        String seen = saw();
        String closed = "java.net.SocketException Socket closed";
        if (!started.equals(closed) || !later.equals(closed) || !again.equals(closed)
                || seen.contains("/echo")) {
            throw new AssertionError(origin + " kept " + kept + " chunked " + chunked + ": "
                    + started + "; " + later + "; " + again + "\n" + seen);
        }
    }

    public static void main(String[] args) throws Exception {
        if (!COMPILED) {
            return;
        }
        CookieHandler.setDefault(DISCONNECTS);
        for (String origin : new String[] {"http://localhost:" + port("plain"),
                "https://localhost:" + port("good")}) {
            for (boolean kept : new boolean[] {false, true}) {
                whole(origin, kept);
                for (boolean chunked : new boolean[] {false, true}) {
                    one(origin, kept, chunked);
                }
            }
        }
        if (calls != 12) {
            throw new AssertionError("the handler was asked " + calls + " times");
        }
    }
}
