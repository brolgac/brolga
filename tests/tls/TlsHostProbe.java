import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.function.Supplier;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.SSLParameters;

/** JVM-only observations from API calls; no JDK implementation or test source is used. */
public class TlsHostProbe {
    interface Open { Socket open() throws Exception; }

    static void probe(String label, Open open) {
        try (SSLSocket socket = (SSLSocket) open.open()) {
            socket.setSoTimeout(60_000);
            SSLParameters parameters = socket.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            socket.setSSLParameters(parameters);
            socket.startHandshake();
            boolean before = socket.getSession().isValid();
            socket.getSession().invalidate();
            System.out.println(label + ": accepted; valid=" + before
                    + "; invalidated=" + socket.getSession().isValid());
        } catch (Exception refused) {
            System.out.println(label + ": " + refused.getClass().getName());
        }
    }

    public static void main(String[] args) throws Exception {
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        int port = Integer.parseInt(args[0]);
        String host = "b\u00fccher.example";
        InetAddress address = InetAddress.getByAddress(host, new byte[] {127, 0, 0, 1});
        probe("String,int", () -> factory.createSocket(host, port));
        probe("String,int,local,int", () -> factory.createSocket(host, port, null, 0));
        probe("InetAddress,int", () -> factory.createSocket(address, port));
        probe("InetAddress,int,local,int", () -> factory.createSocket(address, port, null, 0));
        probe("unconnected/connect", () -> {
            Socket socket = factory.createSocket();
            socket.connect(new InetSocketAddress(address, port));
            return socket;
        });
        probe("layered/String", () -> factory.createSocket(new Socket("127.0.0.1", port), host, port, true));
        try (Socket plain = new Socket("127.0.0.1", port);
             SSLSocket server = (SSLSocket) factory.createSocket(plain, (java.io.InputStream) null, false)) {
            System.out.println("consumed-stream: client-mode=" + server.getUseClientMode());
        }
    }
}
