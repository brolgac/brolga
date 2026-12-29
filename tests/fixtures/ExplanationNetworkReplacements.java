import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;

/** The help pages' examples that use the network. Both halves in one program need too much memory to compile. */
public class ExplanationNetworkReplacements {
    // BEGIN replacement: URIAndURL
    static void exampleURIAndURL() throws Exception {
        java.net.URLConnection connection = java.net.URI.create("http://localhost:8080/").toURL().openConnection();
        connection.setUseCaches(false);
    }
    // END replacement: URIAndURL

    // BEGIN replacement: Sockets
    static void exampleSockets() throws Exception {
        InetAddress host = InetAddress.ofLiteral("127.0.0.1");
        System.out.println(new InetSocketAddress(host, 8080));
    }
    // END replacement: Sockets

    // BEGIN replacement: HttpServer
    static void exampleHttpServer() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.stop(0);
    }
    // END replacement: HttpServer

    // BEGIN replacement: HttpClient
    static void exampleHttpClient() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:8080/")).build();
        HttpClient client = HttpClient.newHttpClient();
        CompletableFuture<Void> printed = client.sendAsync(request, HttpResponse.BodyHandlers.ofLines())
                .thenAccept(response -> response.body().forEach(System.out::println));
        printed.cancel(true);
    }
    // END replacement: HttpClient

    public static void main(String[] args) throws Exception {
        exampleURIAndURL();
        exampleSockets();
        exampleHttpServer();
        exampleHttpClient();
    }
}
