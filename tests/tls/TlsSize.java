import javax.net.ssl.SSLSocketFactory;
public class TlsSize {
    public static void main(String[] args) throws Exception {
        try(var socket=SSLSocketFactory.getDefault().createSocket("localhost",443)) {
            socket.getOutputStream().write(42);
            System.out.println(socket.getInputStream().read());
        }
    }
}
