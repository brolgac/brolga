import java.net.*;
import java.nio.channels.*;
import java.util.concurrent.CountDownLatch;

public class SelectorStop {
    public static void main(String[] args) throws Exception {
        var l = ServerSocketChannel.open().bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        l.configureBlocking(false);
        var s = Selector.open();
        var key = l.register(s, SelectionKey.OP_ACCEPT);
        boolean close = System.getenv("MODE").equals("close");
        var ended = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                if (close) s.close();
                else s.wakeup();
                ended.await();
                System.out.println(s.isOpen() + " " + key.isValid() + " " + l.isOpen());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }));
        var selected = s.selectedKeys();
        Thread.ofPlatform().start(() -> {
            // Only the in-progress selection can keep this monitor locked.
            for (;;) {
                var witness = Thread.ofPlatform().start(() -> { synchronized (selected) {} });
                while (witness.getState() == Thread.State.RUNNABLE) Thread.yield();
                if (witness.getState() == Thread.State.BLOCKED) {
                    System.out.println("ready");
                    return;
                }
            }
        });
        try { System.out.println(s.select()); }
        finally { ended.countDown(); }
    }
}
