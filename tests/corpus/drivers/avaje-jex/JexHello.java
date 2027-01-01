import io.avaje.jex.Jex;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/** The smallest Jex service, with one route. It asks itself once over a socket. */
public class JexHello {
    public static void main(String[] args) throws Exception {
        Jex.Server server = Jex.create().get("/", ctx -> ctx.text("hello")).port(0).start();
        URI address = URI.create("http://localhost:" + server.port() + "/");
        HttpResponse<String> answer = HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(address).build(), HttpResponse.BodyHandlers.ofString());
        System.out.println(answer.statusCode() + " " + answer.body());
        server.shutdown();
    }
}
