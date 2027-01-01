import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.channels.spi.*;
import java.util.*;
import static java.nio.channels.SelectionKey.*;

public class SelectorKeys {
    interface Op { Object run() throws Exception; }

    static void show(Op op) {
        try { System.out.println(op.run()); }
        catch (Exception e) { System.out.println(e.getClass().getSimpleName()); }
    }

    static void state(SelectionKey key) {
        Selector s = key.selector();
        SelectableChannel c = key.channel();
        System.out.println(key.isValid() + " " + s.keys().contains(key) + " "
                + s.selectedKeys().contains(key) + " " + c.isRegistered() + " " + (c.keyFor(s) == key));
    }

    public static void main(String[] args) throws Exception {
        var provider = SelectorProvider.provider();
        try (var l = ServerSocketChannel.open(); var c = SocketChannel.open();
             var s = Selector.open(); AbstractSelector other = provider.openSelector()) {
            l.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            c.connect(l.getLocalAddress());
            try (var p = l.accept()) {
                var keys = s.keys();
                var selected = s.selectedKeys();
                System.out.println((s.provider() == provider) + " " + (s.keys() == keys)
                        + " " + (s.selectedKeys() == selected) + " " + c.isRegistered());
                show(() -> c.register(s, OP_READ));
                c.configureBlocking(false);
                show(() -> c.register(null, 0));
                show(() -> c.keyFor(null));
                show(() -> c.register(s, OP_ACCEPT));
                var k = c.register(s, OP_READ, "a");
                System.out.println((k == c.register(s, OP_WRITE, "b")) + " " + k.attach("c")
                        + " " + k.readyOps() + " " + c.register(s, OP_WRITE).attachment());
                var b = c.register(other, OP_READ);
                show(() -> c.configureBlocking(true).isBlocking());
                show(() -> keys.remove(k));
                show(() -> keys.add(k));
                show(() -> { keys.clear(); return true; });
                show(() -> { var i = keys.iterator(); i.next(); i.remove(); return true; });
                show(() -> selected.add(k));
                show(() -> selected.addAll(List.of()));
                System.out.println(keys.spliterator().characteristics() + " "
                        + selected.spliterator().characteristics());
                show(() -> k.interestOpsOr(OP_ACCEPT));
                System.out.println(k.interestOpsOr(OP_READ) + " " + k.interestOpsAnd(~OP_READ)
                        + " " + k.interestOps());
                System.out.println(s.select() + " " + s.selectNow() + " " + k.isWritable());
                p.write(ByteBuffer.wrap(new byte[]{1}));
                System.out.println(other.select() + " " + b.isReadable());
                k.interestOps(OP_READ);
                System.out.println(s.select() + " " + k.readyOps() + " " + selected.remove(k)
                        + " " + k.readyOps() + " " + s.selectNow() + " " + k.readyOps());
                var i = selected.iterator();
                i.next();
                i.remove();
                System.out.println(selected.size() + " " + s.selectNow());
                System.out.println(selected.removeAll(List.of(k)) + " " + s.selectNow());
                System.out.println(selected.retainAll(List.of()) + " " + s.selectNow());
                var stale = selected.iterator();
                selected.clear();
                show(stale::next);
                s.selectNow();
                k.cancel();
                k.cancel();
                state(k);
                show(k::readyOps);
                show(k::interestOps);
                show(k::isReadable);
                show(() -> k.interestOps(-1));
                show(() -> c.register(s, 0, "after"));
                show(() -> k.attach(null));
                show(() -> c.configureBlocking(true).isBlocking());
                b.cancel();
                show(() -> "before purge " + c.configureBlocking(true).isBlocking());
                s.selectNow();
                state(k);
                other.selectNow();
                state(b);
                c.configureBlocking(true).configureBlocking(false);
                var again = c.register(s, OP_READ);
                s.selectNow();
                c.close();
                state(again);
                show(() -> c.register(s, 0));
                s.selectNow();
                state(again);
                p.configureBlocking(false);
                var last = p.register(s, OP_WRITE);
                s.selectNow();
                s.close();
                s.close();
                System.out.println(keys.size() + " " + selected.size() + " " + last.isValid()
                        + " " + p.isRegistered() + " " + p.isOpen() + " " + (s.wakeup() == s)
                        + " " + (s.provider() == provider));
                show(() -> p.register(s, 0));
                show(s::keys);
                show(s::selectedKeys);
                show(s::selectNow);
                show(s::select);
                show(() -> s.select(1));
                show(() -> s.selectNow(x -> {}));
                show(() -> s.select(x -> {}));
                show(() -> s.select(x -> {}, 1));
            }
        }
    }
}
