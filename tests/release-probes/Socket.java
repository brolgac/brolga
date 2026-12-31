public class Socket {
    public static void main(String[] args) throws Exception {
        java.nio.channels.SocketChannel.open().configureBlocking(false);
    }
}
