import java.nio.channels.*;
import java.nio.channels.spi.*;

public class ChannelSelection {
    public static void main(String[] args) throws Exception {
        SocketChannel client = SocketChannel.open();
        client.configureBlocking(false);
        client.register(null, 0);
        client.register(null, 0, null);
        client.keyFor(null);
        client.isRegistered();
        Selector.open();
        SelectorProvider.provider().openSelector();
    }
}
