import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.channels.*;

public class SelectorCancel {
    static void state(ServerSocketChannel listener, Selector selector, SelectionKey key) {
        System.out.println("registered " + listener.isRegistered() + " "
                + (listener.keyFor(selector) == key) + " " + selector.keys().contains(key));
    }

    public static void main(String[] args) throws Exception {
        try (var listener = ServerSocketChannel.open(); var peer = new Socket(); var s = Selector.open()) {
            listener.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            listener.configureBlocking(false);
            peer.connect(listener.getLocalAddress());
            for (boolean fail : new boolean[]{false, true}) {
                var k = listener.register(s, SelectionKey.OP_ACCEPT);
                try {
                    System.out.println(s.select(key -> {
                        key.cancel();
                        state(listener, s, key);
                        if (fail) throw new IllegalStateException();
                    }));
                } catch (IllegalStateException e) {
                    System.out.println(e.getClass().getName());
                }
                System.out.println("after " + k.isValid());
                state(listener, s, k);
                System.out.println(s.selectNow());
                state(listener, s, k);
            }
            var empty = listener.register(s, 0);
            System.out.println(s.select(1) + " " + empty.readyOps() + " " + s.keys().size());
            empty.cancel();
            System.out.println(s.select(x -> {}, 1) + " " + listener.isRegistered());
        }
    }
}
