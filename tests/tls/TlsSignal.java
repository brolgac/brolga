import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** A stop signal must reach existing socket parking and execute the ordinary Java hooks. */
public class TlsSignal {
    public static void main(String[] args) throws Exception {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook")));
        try (SSLSocket socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket("localhost",Integer.parseInt(args[1]))) {
            if (args[0].equals("read")) {
                socket.startHandshake();
                if (socket.getInputStream().read() != 'a' || socket.getInputStream().read() != 'b')
                    throw new AssertionError();
            }
            System.out.println("ready");
            if (args[0].equals("read")) socket.getInputStream().read();
            else socket.startHandshake();
            throw new AssertionError("blocked operation returned");
        }
    }
}
