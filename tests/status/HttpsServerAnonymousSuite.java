import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.Security;
import java.util.HexFormat;
import javax.net.ssl.SSLContext;

// A server that takes an anonymous suite needs no certificate. A client offers one by hand.
public class HttpsServerAnonymousSuite {
    public static void main(String[] args) throws Exception {
        Security.setProperty("jdk.tls.disabledAlgorithms", "");
        HttpsServer server = HttpsServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(SSLContext.getDefault()) {
            @Override @SuppressWarnings("deprecation")
            public void configure(HttpsParameters params) {
                params.setCipherSuites(new String[] {"TLS_ECDH_anon_WITH_AES_128_CBC_SHA"});
            }
        });
        server.start();
        // A TLS 1.2 hello (RFC 5246, 7.4.1.2) that offers 0xC018, with the x25519 and
        // secp256r1 groups and uncompressed points (RFC 8422).
        byte[] hello = HexFormat.of().parseHex("1603010044" + "01000040" + "0303"
                + "00".repeat(32) + "00" + "0002c018" + "0100" + "0015"
                + "000a00060004001d0017" + "000b00020100" + "ff01000100");
        try (Socket client = new Socket(InetAddress.getLoopbackAddress(),
                server.getAddress().getPort())) {
            client.setSoTimeout(5000);
            client.getOutputStream().write(hello);
            int type = client.getInputStream().read();
            System.out.println(type == 22 ? "the server goes on with the handshake"
                    : "the server answers with a record of type " + type);
        }
        server.stop(0);
    }
}
