import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpsServer;
import com.sun.net.httpserver.spi.HttpServerProvider;
import java.net.InetSocketAddress;
import javax.net.ssl.SSLContext;

/** Each way to a TLS server, of which the class library has none. */
public class HttpsServerCreation {
    public static void main(String[] args) throws Exception {
        var at = new InetSocketAddress(0);
        HttpHandler handler = exchange -> exchange.close();
        System.out.println(HttpsServer.create());
        System.out.println(HttpsServer.create(at, 0));
        System.out.println(HttpsServer.create(at, 0, "/", handler));
        System.out.println(HttpServerProvider.provider().createHttpsServer(at, 0));
        System.out.println(SSLContext.getDefault().getServerSocketFactory());
    }
}
