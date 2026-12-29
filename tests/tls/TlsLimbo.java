import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * One handshake for each line "case TAB peer name" of the file TLS_CASES, run by
 * tests/tls/limbo.py. The peer is told the case in the clear and answers once it has the case's
 * certificates and time; TLS then starts on that connection under the case's peer name.
 */
public class TlsLimbo {
    public static void main(String[] args) throws IOException {
        var factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        int port = Integer.parseInt(System.getenv("TLS_PORT"));
        for (var line : Files.readAllLines(Path.of(System.getenv("TLS_CASES")))) {
            var fields = line.split("\t", 2);
            System.out.println("begin\t" + fields[0]);
            System.out.flush();
            System.out.println(fields[0] + "\t" + connect(factory, port, fields[0], fields[1]));
            System.out.flush();
        }
    }

    private static String connect(SSLSocketFactory factory, int port, String id, String peer) {
        try (var plain = new Socket("127.0.0.1", port)) {
            plain.setSoTimeout(60_000);
            plain.getOutputStream().write((id + "\n").getBytes(StandardCharsets.UTF_8));
            if (plain.getInputStream().read() != '+') {
                return "unready";
            }
            try (var socket = (SSLSocket) factory.createSocket(plain, peer, port, true)) {
                socket.startHandshake();
                return "accepted";
            }
        } catch (IOException | RuntimeException refused) {
            var message = String.valueOf(refused.getMessage()).replace('\n', ' ').replace('\t', ' ');
            return "refused\t" + refused.getClass().getName() + "\t" + message;
        }
    }
}
