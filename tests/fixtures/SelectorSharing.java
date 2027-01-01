import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import static java.nio.channels.SelectionKey.*;

public class SelectorSharing {
    static void batch(ServerSocketChannel l) throws Exception {
        int count = 145;
        try (var a = Selector.open(); var b = Selector.open()) {
            var channels = new SocketChannel[count];
            var peers = new SocketChannel[count];
            for (int i = 0; i < count; i++) {
                var c = channels[i] = SocketChannel.open();
                c.connect(l.getLocalAddress());
                peers[i] = l.accept();
                c.configureBlocking(false);
                c.register(a, OP_READ);
                c.register(b, OP_READ);
            }
            System.out.println(a.selectNow() + " " + b.selectNow());
            var byteBuffer = ByteBuffer.allocate(1);
            for (var p : peers) p.write(byteBuffer.clear());
            System.out.println(a.select() + " " + b.select());
            a.selectedKeys().clear();
            System.out.println(b.selectNow() + " " + a.selectNow());
            for (var c : channels) c.read(byteBuffer.clear());
            a.selectedKeys().clear();
            b.selectedKeys().clear();
            System.out.println(b.selectNow() + " " + a.selectNow());
            for (var c : channels) c.close();
            for (var p : peers) p.close();
            a.selectNow();
            b.selectNow();
            System.out.println(a.keys().size() + " " + b.keys().size());
        }
    }

    static void mixed(ServerSocketChannel l) throws Exception {
        try (var first = Selector.open(); var second = Selector.open(); var c = SocketChannel.open()) {
            c.connect(l.getLocalAddress());
            try (var peer = l.accept(); var ordinary = new Socket()) {
                ordinary.connect(l.getLocalAddress());
                try (var blocking = l.accept()) {
                    c.configureBlocking(false);
                    var key = c.register(first, OP_READ);
                    c.register(second, OP_READ);
                    var worker = Thread.startVirtualThread(() -> {
                        try {
                            var bytes = ByteBuffer.allocate(1);
                            blocking.read(bytes);
                            peer.write(bytes.flip());
                            blocking.write(bytes.rewind());
                        } catch (Exception e) { throw new RuntimeException(e); }
                    });
                    var sender = Thread.ofPlatform().start(() -> {
                        try {
                            ordinary.getOutputStream().write(42);
                            if (ordinary.getInputStream().read() != 42) throw new AssertionError();
                        } catch (Exception e) { throw new RuntimeException(e); }
                    });
                    int[] result = new int[1];
                    var waiter = Thread.startVirtualThread(() -> {
                        try { result[0] = second.select(); }
                        catch (Exception e) { throw new RuntimeException(e); }
                    });
                    int n = first.select();
                    worker.join();
                    sender.join();
                    waiter.join();
                    System.out.println(n + " " + result[0] + " " + key.readyOps());
                    var data = ByteBuffer.allocate(1);
                    c.read(data);
                    first.selectedKeys().clear();
                    System.out.println(data.get(0) + " " + first.selectNow());
                    key.cancel();
                    first.selectNow();
                    System.out.println(c.register(first, OP_WRITE) != key);
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        try (var l = ServerSocketChannel.open()) {
            l.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            batch(l);
            mixed(l);
        }
    }
}
