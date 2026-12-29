import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.Security;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocketFactory;

/**
 * Whether the first use of TLS refuses a setting, for a socket connected by name or address, an
 * unconnected and a layered one. Arguments are a property name and its value, with "security" in
 * front for a security property, or none. Settings are read once, so each is a run of its own. A JVM follows these settings itself, so this runs compiled only.
 */
public class TlsSettings {
    interface Use {
        void run() throws IOException;
    }

    public static void main(String[] args) throws IOException {
        boolean security = args.length == 3;
        if (security) {
            Security.setProperty(args[1], args[2]);
        } else if (args.length == 2) {
            System.setProperty(args[0], args[1]);
        }
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        // Port 0 has no listener: a use that gets to TCP was not refused.
        report("connected", () -> factory.createSocket("localhost", 0).close());
        InetAddress loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        report("address", () -> factory.createSocket(loopback, 0).close());
        report("unconnected", () -> {
            try (Socket socket = factory.createSocket()) {
                socket.connect(new InetSocketAddress("localhost", 0));
            }
        });
        try (ServerSocket server = new ServerSocket(0);
                Socket plain = new Socket("localhost", server.getLocalPort())) {
            report("layered", () ->
                    factory.createSocket(plain, "localhost", server.getLocalPort(), false).close());
        }
        // A change after the first use has no effect, whichever way that use went.
        if (args.length == 2) {
            System.clearProperty(args[0]);
        } else {
            System.setProperty("javax.net.ssl.trustStore", "set-too-late");
            Security.setProperty("jdk.tls.disabledAlgorithms", "set-too-late");
        }
        report("after a change", () -> factory.createSocket("localhost", 0).close());
    }

    static void report(String style, Use use) {
        String result = "accepted";
        try {
            use.run();
        } catch (SSLException refused) {
            result = refused.getMessage();
        } catch (IOException transport) {
            // Nothing listens on the port.
        }
        System.out.println(style + ": " + result);
    }
}
