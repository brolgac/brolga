import javax.net.SocketFactory;
import java.net.Socket;

/** An ordinary factory must not retain TLS or its cleanup daemon. */
public class SocketFactoryPlain {
    public static void main(String[] args) throws Exception {
        try (Socket socket = SocketFactory.getDefault().createSocket()) {
            System.out.println(socket.isConnected() + " " + socket.isClosed());
        }
    }
}
