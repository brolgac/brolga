import java.nio.channels.SelectableChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.channels.spi.AbstractSelectableChannel;
import java.nio.channels.spi.AbstractSelector;
import java.nio.channels.spi.SelectorProvider;
import java.util.HashSet;
import java.util.Set;

/** The type and the message of each exception that a wrong argument or state gives. */
public class ChannelMessages {
    interface Step { Object run() throws Exception; }

    static void show(String label, Step step) {
        try {
            step.run();
            System.out.println(label + ": done");
        } catch (Exception e) {
            System.out.println(label + ": " + e.getClass().getName() + " " + e.getMessage());
        }
    }

    /** A selector of the program, which gets the default consumer methods. */
    static class Own extends AbstractSelector {
        Own() { super(SelectorProvider.provider()); }
        protected void implCloseSelector() {}
        protected SelectionKey register(AbstractSelectableChannel c, int ops, Object att) { return null; }
        public Set<SelectionKey> keys() { return Set.of(); }
        public Set<SelectionKey> selectedKeys() { return new HashSet<>(); }
        public int selectNow() { return 0; }
        public int select(long timeout) { return 0; }
        public int select() { return 0; }
        public Selector wakeup() { return this; }
    }

    static void selector(String label, Selector s) {
        show(label + " select(-1)", () -> s.select(-1));
        show(label + " select(action, -1)", () -> s.select(k -> {}, -1));
        show(label + " select(null, 0)", () -> s.select(null, 0));
        show(label + " select(null)", () -> s.select(null));
        show(label + " selectNow(null)", () -> s.selectNow(null));
    }

    static void key(Selector s, SelectableChannel c, int ops, int wrong) throws Exception {
        show("register while blocking", () -> c.register(s, ops));
        c.configureBlocking(false);
        show("register wrong ops", () -> c.register(s, wrong));
        SelectionKey key = c.register(s, ops);
        show("interestOps wrong", () -> key.interestOps(wrong));
        show("interestOpsOr wrong", () -> key.interestOpsOr(wrong));
        show("blocking while registered", () -> c.configureBlocking(true));
        key.cancel();
        show("interestOps cancelled", () -> key.interestOps(ops));
        show("interestOps() cancelled", key::interestOps);
        show("readyOps cancelled", key::readyOps);
        show("register again", () -> c.register(s, ops));
    }

    public static void main(String[] args) throws Exception {
        var s = Selector.open();
        selector("built-in", s);
        selector("own", new Own());
        var client = SocketChannel.open();
        var server = ServerSocketChannel.open();
        key(s, client, SelectionKey.OP_CONNECT, SelectionKey.OP_ACCEPT);
        key(s, server, SelectionKey.OP_ACCEPT, SelectionKey.OP_READ);
        s.close();
        selector("closed", s);
        show("register closed selector", () -> client.register(s, SelectionKey.OP_READ));
        client.close();
        server.close();
        show("register closed channel", () -> client.register(s, SelectionKey.OP_READ));
        show("configureBlocking closed channel", () -> client.configureBlocking(true));
    }
}
