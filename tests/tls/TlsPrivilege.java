import java.io.IOException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Only the binding's use of default roots/configuration is under test. */
public class TlsPrivilege {
    public static void main(String[] args) throws Exception {
        boolean accepted;
        try (SSLSocket socket=(SSLSocket)SSLSocketFactory.getDefault().createSocket("localhost",Integer.parseInt(args[0]))) {
            socket.startHandshake(); accepted=true;
        } catch (IOException refused) { accepted=false; }
        if (accepted != Boolean.parseBoolean(args[1])) throw new AssertionError("unexpected privileged environment result");
        System.out.println(accepted ? "accepted" : "refused");
    }
}
