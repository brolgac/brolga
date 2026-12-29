import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;

/**
 * A kept connection that the peer ends, or resets, while no thread of the program's runs: the next
 * request goes on another. The peer is the test's and {@code args[0]} is its port; it ends the
 * connection a moment after it has answered a path that ends in {@code /one}, and then puts a file
 * named after the request's number into the folder {@code args[1]}.
 */
public class UrlHttpEnded {
    public static void main(String[] args) throws Exception {
        var peer = new InetSocketAddress("127.0.0.1", Integer.parseInt(args[0]));
        int cell = 0;
        for (String client : new String[] {"url", "client"}) {
            for (String route : new String[] {"origin", "proxy"}) {
                for (String end : new String[] {"end", "reset"}) {
                    for (String body : new String[] {"none", "bytes", "fixed", "chunked"}) {
                        boolean proxied = route.equals("proxy");
                        Path ended = Path.of(args[1], "" + cell);
                        String base = (proxied ? "http://nohost.invalid/"
                                : "http://127.0.0.1:" + peer.getPort() + "/") + end + "/" + cell++;
                        var http = HttpClient.newBuilder()
                                .proxy(ProxySelector.of(proxied ? peer : null)).build();
                        var through = proxied ? new Proxy(Proxy.Type.HTTP, peer) : Proxy.NO_PROXY;
                        String first;
                        String second;
                        if (client.equals("url")) {
                            first = url(base + "/one", through, "none");
                            await(ended);
                            second = url(base + "/two", through, body);
                        } else {
                            first = client(http, base + "/one", "none");
                            await(ended);
                            second = client(http, base + "/two", body);
                        }
                        System.out.println(client + " " + route + " " + end + " " + body + ": "
                                + first + ", " + second);
                    }
                }
            }
        }
        System.exit(0);
    }

    /**
     * Waits until the peer has ended the connection, and a moment more, with no call that lets
     * another thread run. In the moment the threads of a JVM's client can see the end.
     */
    static void await(Path ended) {
        long limit = System.nanoTime() + 60_000_000_000L;
        while (!Files.exists(ended)) {
            if (System.nanoTime() > limit) {
                throw new AssertionError("the peer has not ended the connection");
            }
        }
        for (long until = System.nanoTime() + 300_000_000L; System.nanoTime() < until;) {
        }
    }

    static String url(String address, Proxy through, String body) {
        try {
            var connection = (HttpURLConnection) URI.create(address).toURL().openConnection(through);
            connection.setReadTimeout(20000);
            if (!body.equals("none")) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                switch (body) {
                    case "fixed" -> connection.setFixedLengthStreamingMode(5);
                    case "chunked" -> connection.setChunkedStreamingMode(64);
                    default -> { }
                }
                try (var out = connection.getOutputStream()) {
                    out.write("abcde".getBytes());
                }
            }
            return connection.getResponseCode() + " "
                    + new String(connection.getInputStream().readAllBytes());
        } catch (IOException e) {
            return "! " + e.getClass().getSimpleName();
        }
    }

    static String client(HttpClient http, String address, String body) {
        var request = HttpRequest.newBuilder(URI.create(address));
        if (!body.equals("none")) {
            var bytes = HttpRequest.BodyPublishers.ofString("abcde");
            request.POST(switch (body) {
                case "bytes" -> bytes;
                case "fixed" -> HttpRequest.BodyPublishers.fromPublisher(bytes, 5);
                default -> HttpRequest.BodyPublishers.ofInputStream(
                        () -> new ByteArrayInputStream("abcde".getBytes()));
            });
        }
        try {
            var answer = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return answer.statusCode() + " " + answer.body();
        } catch (IOException | InterruptedException e) {
            return "! " + e.getClass().getSimpleName();
        }
    }
}
