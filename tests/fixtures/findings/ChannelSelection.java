import java.nio.channels.*;
import java.nio.channels.spi.*;
import java.net.StandardProtocolFamily;

public class ChannelSelection {
    public static void main(String[] args) throws Exception {
        try (var sel = Selector.open(); var client = SocketChannel.open()) {
            client.configureBlocking(false);
            client.register(sel, 0);
            client.register(sel, 0, null);
            client.keyFor(sel);
            client.isRegistered();
            SelectorProvider.provider().openSelector();
        }
        SocketChannel.open(StandardProtocolFamily.INET);
        ServerSocketChannel.open(StandardProtocolFamily.INET6);
        SelectorProvider.provider().openPipe();
        SelectorProvider.provider().openDatagramChannel();
    }
}
