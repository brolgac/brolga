import java.net.Socket;

// The socket implementation cannot be replaced by a program.
public class SocketImplementation {
    @SuppressWarnings("deprecation")
    public static void main(String[] args) throws Exception {
        Socket.setSocketImplFactory(null);
    }
}
