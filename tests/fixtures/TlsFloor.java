import java.io.IOException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** What each `name:port` argument is reached with, under the machine's OpenSSL configuration. */
public class TlsFloor {
    public static void main(String[] args) {
        StringBuilder line = new StringBuilder();
        for (String argument : args) {
            String[] server = argument.split(":");
            String result;
            try (SSLSocket socket = (SSLSocket) SSLSocketFactory.getDefault()
                    .createSocket("localhost", Integer.parseInt(server[1]))) {
                socket.startHandshake();
                result = socket.getSession().getProtocol();
            } catch (IOException refused) {
                result = "refused";
            }
            line.append(line.isEmpty() ? "" : ", ").append(server[0]).append(' ').append(result);
        }
        System.out.println(line);
    }
}
