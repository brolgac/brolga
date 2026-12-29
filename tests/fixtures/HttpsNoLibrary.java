import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * Where the TLS library cannot be loaded, {@code http} works as before and {@code https} fails
 * with an exception that names the library. The argument is what the exception must name.
 */
public class HttpsNoLibrary {
    static void serve(ServerSocket listener) {
        while (true) {
            try (Socket socket = listener.accept()) {
                socket.setSoTimeout(60_000);
                var in = socket.getInputStream();
                StringBuilder head = new StringBuilder();
                for (int c; !head.toString().endsWith("\r\n\r\n") && (c = in.read()) >= 0;) {
                    head.append((char) c);
                }
                socket.getOutputStream().write(
                        "HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: 2\r\n\r\nok"
                                .getBytes());
            } catch (IOException ended) {
                if (listener.isClosed()) {
                    return;
                }
            }
        }
    }

    static String client(HttpClient client, String url) {
        try {
            var answer = client.send(HttpRequest.newBuilder(URI.create(url)).build(),
                    HttpResponse.BodyHandlers.ofString());
            return answer.statusCode() + " " + answer.body();
        } catch (IOException | InterruptedException thrown) {
            return "failed: " + thrown;
        }
    }

    static String url(String url) {
        try {
            var connection = (HttpURLConnection) URI.create(url).toURL()
                    .openConnection(Proxy.NO_PROXY);
            try (var body = connection.getInputStream()) {
                return connection.getResponseCode() + " " + new String(body.readAllBytes());
            }
        } catch (IOException thrown) {
            return "failed: " + thrown;
        }
    }

    public static void main(String[] args) throws IOException {
        boolean compiled = System.getProperty("java.vm.name").equals("brolgac");
        var listener = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        Thread server = Thread.ofPlatform().daemon().start(() -> serve(listener));
        String at = "://127.0.0.1:" + listener.getLocalPort() + "/";
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        System.out.println(client(client, "http" + at));
        System.out.println(url("http" + at));
        // The JVM brings its own TLS, and fails here because the server speaks none.
        for (String outcome : new String[] {client(client, "https" + at), url("https" + at)}) {
            if (compiled && !outcome.contains(args[0])) {
                throw new AssertionError(outcome);
            }
            System.out.println(outcome.startsWith("failed: "));
        }
        System.out.println(client(client, "http" + at));
        client.close();
        listener.close();
    }
}
