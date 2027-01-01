import java.nio.channels.SocketChannel;

public class SocketChannels {
    public static void main(String[] args) throws Exception {
        SocketChannel.open(java.net.StandardProtocolFamily.INET);
    }
}
