import java.net.Socket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** API-only JVM observations that settle layered metadata and half-close behavior. */
public class TlsSurfaceProbe {
    interface Action { void run() throws Exception; }
    static void show(String label, Action action) {
        try { action.run(); System.out.println(label + ": ok"); }
        catch (Exception e) { System.out.println(label + ": " + e.getClass().getName()); }
    }
    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        for (boolean autoClose : new boolean[] {true,false}) {
        System.out.println("autoClose="+autoClose);
        try (Socket raw = new Socket("localhost", port);
             SSLSocket socket = (SSLSocket) factory.createSocket(raw, "localhost", 443, autoClose)) {
            socket.startHandshake();
            System.out.println("layered getPort logical=" + (socket.getPort() == 443)
                    + " transport=" + (socket.getPort() == port)
                    + " session logical=" + (socket.getSession().getPeerPort() == 443));
            show("early shutdownInput", socket::shutdownInput);
            System.out.println("inputShutdown=" + socket.isInputShutdown() + " closed=" + socket.isClosed() + " rawInput=" + raw.isInputShutdown());
            show("read after early shutdown", () -> System.out.println("read=" + socket.getInputStream().read()));
            show("shutdownOutput", socket::shutdownOutput);
            show("shutdownOutput twice", socket::shutdownOutput);
            show("shutdownInput twice", socket::shutdownInput);
            System.out.println("outputShutdown=" + socket.isOutputShutdown() + " rawOutput=" + raw.isOutputShutdown());
            socket.close();
            System.out.println("rawClosed=" + raw.isClosed() + " validAfterClose=" + socket.getSession().isValid());
        }
        }
    }
}
