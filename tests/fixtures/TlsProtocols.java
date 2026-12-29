import java.io.IOException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** The protocol each server is reached with under one value of jdk.tls.client.protocols. */
public class TlsProtocols {
    public static void main(String[] args) {
        if (args.length == 1) {
            System.setProperty("jdk.tls.client.protocols", args[0]);
        }
        for (String server : new String[] {"BOTH", "TLS12", "TLS13"}) {
            int port = Integer.parseInt(System.getenv("TLS_" + server + "_PORT"));
            try (SSLSocket socket =
                    (SSLSocket) SSLSocketFactory.getDefault().createSocket("localhost", port)) {
                socket.startHandshake();
                System.out.println(server + ": " + socket.getSession().getProtocol());
            } catch (IOException refused) {
                System.out.println(server + ": refused");
            }
        }
    }
}
