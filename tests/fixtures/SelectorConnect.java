import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import static java.nio.channels.SelectionKey.*;

public class SelectorConnect {
    static void connect(boolean refused, boolean reset) throws Exception {
        try (var l = ServerSocketChannel.open(); var c = SocketChannel.open();
             var ready = Selector.open(); var accepting = Selector.open()) {
            l.configureBlocking(false);
            var accept = l.register(accepting, OP_ACCEPT);
            l.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            SocketAddress address = l.getLocalAddress();
            if (refused) {
                l.close();
                accepting.selectNow();
            }
            c.configureBlocking(false);
            var k = c.register(ready, c.validOps());
            try {
                if (!c.connect(address)) {
                    ready.select();
                    if (!k.isConnectable()) throw new AssertionError();
                    ready.selectedKeys().clear();
                    while (!c.finishConnect()) ready.select();
                }
                if (refused) throw new AssertionError();
            } catch (ConnectException expected) {
                System.out.println(expected.getClass().getName() + " " + c.isOpen() + " " + k.isValid());
                return;
            }
            System.out.println(accepting.select() + " " + accept.isAcceptable());
            try (var peer = l.accept()) {
                ready.selectedKeys().clear();
                System.out.println(ready.selectNow() + " " + k.readyOps());
                k.interestOps(OP_CONNECT);
                ready.selectedKeys().clear();
                System.out.println(ready.selectNow());
                k.interestOps(OP_READ);
                if (reset) {
                    peer.setOption(StandardSocketOptions.SO_LINGER, 0);
                    peer.close();
                } else peer.shutdownOutput();
                System.out.println(ready.select() + " " + k.isReadable());
                k.interestOps(c.validOps());
                ready.selectedKeys().clear();
                System.out.println(ready.selectNow() + " " + k.readyOps());
                try { System.out.println(c.read(ByteBuffer.allocate(1))); }
                catch (SocketException e) { System.out.println(e.getClass().getName()); }
                if (!reset) {
                    c.shutdownInput();
                    ready.selectedKeys().clear();
                    k.interestOps(OP_READ);
                    System.out.println(ready.selectNow() + " " + k.readyOps());
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        connect(true, false);
        connect(false, false);
        connect(false, true);
    }
}
