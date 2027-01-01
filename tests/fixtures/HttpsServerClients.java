import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocket;

/** The JDK's own TLS client is refused by an HTTPS server with the default context. */
public class HttpsServerClients {
    public static void main(String[] args) throws Exception {
        HttpsServer server = HttpsServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0, "/", exchange -> {
                    System.out.println("A HANDLER RAN");
                    exchange.close();
                });
        server.setHttpsConfigurator(new HttpsConfigurator(SSLContext.getDefault()));
        server.start();
        for (String protocol : new String[] {"TLSv1.3", "TLSv1.2"}) {
            try (SSLSocket client = (SSLSocket) SSLContext.getDefault().getSocketFactory()
                    .createSocket(InetAddress.getLoopbackAddress(), server.getAddress().getPort())) {
                client.setSoTimeout(5000);
                client.setEnabledProtocols(new String[] {protocol});
                client.startHandshake();
                System.out.println("HANDSHAKE DONE");
            } catch (SSLHandshakeException e) {
                System.out.println(protocol + " refused "
                        + e.getMessage().contains("handshake"));
            }
        }
        server.stop(0);
    }
}
