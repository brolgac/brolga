import java.lang.ref.WeakReference;
import java.net.*;
import java.nio.channels.*;

public class SelectorLifetime {
    private static WeakReference<?> selector, channel, key;

    private static SelectionKey open() throws Exception {
        var s = Selector.open();
        var c = ServerSocketChannel.open().bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        c.configureBlocking(false);
        var k = c.register(s, SelectionKey.OP_ACCEPT);
        s.selectNow();
        selector = new WeakReference<>(s);
        channel = new WeakReference<>(c);
        key = new WeakReference<>(k);
        return k;
    }

    private static void hold() throws Exception {
        var k = open();
        System.gc();
        System.out.println((k.selector() == selector.get()) + " " + (k.channel() == channel.get()));
        try (var peer = SocketChannel.open()) {
            peer.connect(((ServerSocketChannel) k.channel()).getLocalAddress());
            System.out.println(k.selector().select() + " " + k.isAcceptable());
        }
    }

    public static void main(String[] args) throws Exception {
        hold();
        for (int i = 0; i < 32; i++) {
            System.gc();
            if (selector.get() == null && key.get() == null && channel.get() == null) break;
            Thread.yield();
        }
        System.out.println((selector.get() == null) + " " + (key.get() == null)
                + " " + (channel.get() == null));
    }
}
