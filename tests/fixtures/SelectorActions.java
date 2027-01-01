import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import static java.nio.channels.SelectionKey.*;

public class SelectorActions {
    public static void main(String[] args) throws Exception {
        try (var l = ServerSocketChannel.open(); var c = SocketChannel.open(); var s = Selector.open()) {
            l.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            c.connect(l.getLocalAddress());
            try (var p = l.accept()) {
                c.configureBlocking(false);
                p.configureBlocking(false);
                var k = c.register(s, OP_READ);
                p.write(ByteBuffer.wrap(new byte[]{37}));
                System.out.println(s.select(key -> {
                    try {
                        var data = ByteBuffer.allocate(1);
                        System.out.println(c.read(data) + " " + data.get(0) + " " + key.isReadable());
                        key.interestOps(OP_WRITE);
                        Thread.currentThread().interrupt();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }));
                System.out.println(Thread.interrupted() + " " + k.isValid() + " " + s.selectedKeys().size());
                System.out.println(s.selectNow());
                System.out.println(s.select(key -> {
                    System.out.println(Thread.holdsLock(s) + " " + Thread.holdsLock(s.selectedKeys())
                            + " " + s.selectedKeys().size() + " " + key.readyOps());
                    try {
                        s.selectNow();
                    } catch (IllegalStateException e) {
                        System.out.println(e.getClass().getSimpleName());
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                    key.attach("attached");
                    key.interestOps(0);
                    s.wakeup();
                }));
                System.out.println(k.attachment() + " " + s.select() + " " + s.selectedKeys().remove(k));
                k.interestOps(OP_WRITE);
                try {
                    s.selectNow(key -> { throw new UnsupportedOperationException(); });
                } catch (UnsupportedOperationException expected) {
                    System.out.println(s.selectNow());
                }
                System.out.println(s.select(key -> {
                    s.selectedKeys().clear();
                    key.cancel();
                    try {
                        p.register(s, OP_WRITE);
                        c.close();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }, 10000));
                System.out.println(k.isValid() + " " + s.selectNow() + " " + s.keys().size());
                try {
                    s.selectNow(key -> {
                        try { s.close(); }
                        catch (Exception e) { throw new RuntimeException(e); }
                    });
                } catch (ClosedSelectorException expected) {
                    System.out.println(s.isOpen() + " " + p.isRegistered());
                }
            }
        }
    }
}
