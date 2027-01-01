import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.channels.*;
import java.nio.channels.spi.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;

// A program's own channel, selector and key show which checks `register` makes, in which order,
// and which locks it holds. OpenJDK settles each line except `closeChannel` and `foreign key closed
// while added`, which are listed differences.
public class SelectorRegister {
    static final StringBuilder log = new StringBuilder();
    static Channel_ current;

    static void note(String s) { log.append(" [").append(s).append(']'); }

    static String locks(Own s) {
        return (Thread.holdsLock(current.blockingLock()) ? "mode" : "-") + " "
                + (Thread.holdsLock(s.retired()) ? "retired" : "-");
    }

    static final class Channel_ extends AbstractSelectableChannel {
        Channel_(SelectorProvider p) { super(p); }
        public int validOps() { note("validOps"); return SelectionKey.OP_READ | SelectionKey.OP_WRITE; }
        protected void implCloseSelectableChannel() {}
        protected void implConfigureBlocking(boolean block) {}
    }

    static final class Key extends AbstractSelectionKey {
        final SelectableChannel channel;
        final Own selector;
        int ops;
        CountDownLatch entered, release;

        Key(SelectableChannel channel, Own selector, int ops) {
            this.channel = channel;
            this.selector = selector;
            this.ops = ops;
        }

        public SelectableChannel channel() { return channel; }
        public Selector selector() { return selector; }
        public int interestOps() { return ops; }
        public SelectionKey interestOps(int next) {
            note("interestOps " + next + " " + attachment() + " " + locks(selector));
            pause(entered, release);
            if (!isValid()) throw new CancelledKeyException();
            ops = next;
            return this;
        }
        public int readyOps() { return 0; }
    }

    static final class Own extends AbstractSelector {
        String behave = "";
        CountDownLatch entered, release;
        SelectionKey given;
        Runnable drops;

        Own(SelectorProvider p) { super(p); }
        Set<SelectionKey> retired() { return cancelledKeys(); }
        void drop(SelectionKey key) { deregister((AbstractSelectionKey) key); }

        protected SelectionKey register(AbstractSelectableChannel channel, int ops, Object att) {
            note("register " + ops + " " + att + " " + locks(this) + " " + isOpen());
            pause(entered, release);
            if (behave.equals("null")) return null;
            if (behave.equals("given")) return given;
            if (behave.equals("drop")) drops.run();
            try {
                if (behave.equals("nullClose")) {
                    channel.close();
                    return null;
                }
                if (behave.equals("throw")) throw new UnsupportedOperationException();
                if (behave.equals("closeSelector")) close();
                // `close` on the registering thread does not see the new key yet.
                if (behave.equals("closeChannel")) channel.close();
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            var key = new Key(channel, this, ops);
            key.attach(att);
            return key;
        }
        protected void implCloseSelector() {}
        public Set<SelectionKey> keys() { return Set.of(); }
        public Set<SelectionKey> selectedKeys() { return Set.of(); }
        public int selectNow() { return 0; }
        public int select(long timeout) { return 0; }
        public int select() { return 0; }
        public Selector wakeup() { return this; }
    }

    // A key that is no AbstractSelectionKey.
    static final class Foreign extends SelectionKey {
        int cancels;
        public SelectableChannel channel() { return null; }
        public Selector selector() { return null; }
        public boolean isValid() { return cancels == 0; }
        public void cancel() { cancels++; }
        public int interestOps() { return 0; }
        public SelectionKey interestOps(int ops) { return this; }
        public int readyOps() { return 0; }
    }

    // A selector that is not an AbstractSelector.
    static final class Bare extends Selector {
        public boolean isOpen() { note("isOpen"); return true; }
        public SelectorProvider provider() { note("provider"); return SelectorProvider.provider(); }
        public Set<SelectionKey> keys() { return Set.of(); }
        public Set<SelectionKey> selectedKeys() { return Set.of(); }
        public int selectNow() { return 0; }
        public int select(long timeout) { return 0; }
        public int select() { return 0; }
        public Selector wakeup() { return this; }
        public void close() {}
    }

    static void pause(CountDownLatch entered, CountDownLatch release) {
        if (entered == null) return;
        entered.countDown();
        try { release.await(); } catch (InterruptedException e) { throw new AssertionError(e); }
    }

    interface Call { Object run() throws Exception; }

    static String attempt(Call call) {
        try { return String.valueOf(call.run()); }
        catch (Exception e) { return e.getClass().getSimpleName(); }
    }

    static String describe(SelectionKey key) {
        return key == null ? "null" : "key " + key.isValid() + " " + key.attachment();
    }

    static final class Task {
        final Thread thread;
        volatile String out = "pending";

        Task(Call call) {
            thread = new Thread(() -> out = attempt(call));
            thread.start();
        }

        // Waits until the thread waits for a monitor or has ended. A JVM thread can be BLOCKED
        // for a moment while it loads a class, so the state has to last.
        String settle() throws InterruptedException {
            while (true) {
                var state = thread.getState();
                if (state == Thread.State.TERMINATED) return "done";
                if (state == Thread.State.BLOCKED) {
                    Thread.sleep(200);
                    if (thread.getState() == Thread.State.BLOCKED) return "blocked";
                }
                Thread.yield();
            }
        }

        String join() throws InterruptedException {
            thread.join();
            return out;
        }
    }

    static Channel_ channel(SelectorProvider provider, boolean block) throws IOException {
        var c = new Channel_(provider);
        current = c;
        c.configureBlocking(block);
        return c;
    }

    static void matrix() throws Exception {
        var provider = SelectorProvider.provider();
        for (String state : new String[]{"open", "blocking", "closed", "closedBlocking", "noProvider"}) {
            for (int ops : new int[]{1, 0, 16, -1}) {
                for (String kind : new String[]{"own", "null", "closed", "noProvider", "bare"}) {
                    var c = channel(state.equals("noProvider") ? null : provider,
                            state.endsWith("locking"));
                    if (state.startsWith("closed")) c.close();
                    Selector s = switch (kind) {
                        case "own" -> new Own(provider);
                        case "closed" -> {
                            var closed = new Own(provider);
                            closed.close();
                            yield closed;
                        }
                        case "noProvider" -> new Own(null);
                        case "bare" -> new Bare();
                        default -> null;
                    };
                    log.setLength(0);
                    var out = attempt(() -> describe(c.register(s, ops, "a")));
                    System.out.println(state + " " + ops + " " + kind + ": " + out + log + " " + c.isRegistered());
                }
            }
        }
    }

    // A second registration with the same selector.
    static void again() throws Exception {
        for (String state : new String[]{"valid", "cancelled", "selectorClosed", "channelClosed",
                "selectorClosedCancelled"}) {
            for (int ops : new int[]{4, 16}) {
                for (String att : new String[]{"new", null}) {
                    var c = channel(SelectorProvider.provider(), false);
                    var s = new Own(SelectorProvider.provider());
                    var key = (Key) c.register(s, 1, "old");
                    if (state.endsWith("ancelled")) key.cancel();
                    if (state.startsWith("selectorClosed")) s.close();
                    if (state.equals("channelClosed")) c.close();
                    log.setLength(0);
                    var out = attempt(() -> c.register(s, ops, att) == key);
                    System.out.println(state + " " + ops + " " + att + ": " + out + log + " "
                            + key.attachment() + " " + key.ops + " " + key.isValid());
                }
            }
        }
    }

    static void ownRegister() throws Exception {
        for (String behave : new String[]{"throw", "closeSelector", "closeChannel"}) {
            var c = channel(SelectorProvider.provider(), false);
            var s = new Own(SelectorProvider.provider());
            s.behave = behave;
            log.setLength(0);
            var out = attempt(() -> describe(c.register(s, 1, "a")));
            System.out.println(behave + ": " + out + log + " " + c.isRegistered() + " "
                    + describe(c.keyFor(s)) + " " + s.isOpen() + " " + c.isOpen());
        }
    }

    // Another thread waits for the blocking lock while this one changes what `register` checks.
    static void waitingForMode(String what) throws Exception {
        var c = channel(SelectorProvider.provider(), false);
        var s = new Own(SelectorProvider.provider());
        int ops = what.equals("invalid") ? 16 : 1;
        if (what.equals("closedBefore")) c.close();
        if (what.equals("existing")) c.register(s, 1, "old");
        Task task;
        String during;
        synchronized (c.blockingLock()) {
            task = new Task(() -> describe(c.register(what.equals("null") ? null : s, ops, "a")));
            during = task.settle();
            switch (what) {
                case "close" -> {
                    var closer = new Task(() -> { c.close(); return "closed"; });
                    during += " " + closer.settle();
                }
                case "closeSelector" -> s.close();
                case "setBlocking" -> c.configureBlocking(true);
                case "registerSame" -> c.register(s, 4, "main");
                default -> {}
            }
        }
        System.out.println(what + ": " + during + ", " + task.join() + " " + c.isRegistered());
    }

    // Another thread calls in while the selector's `register` runs.
    static void duringRegister(String what) throws Exception {
        var c = channel(SelectorProvider.provider(), false);
        var s = new Own(SelectorProvider.provider());
        s.entered = new CountDownLatch(1);
        s.release = new CountDownLatch(1);
        var made = new SelectionKey[1];
        var task = new Task(() -> { made[0] = c.register(s, 1, "a"); return "registered"; });
        s.entered.await();
        var other = new Task(() -> switch (what) {
            case "close" -> { c.close(); yield "closed"; }
            case "configure" -> { c.configureBlocking(true); yield "blocking"; }
            case "register" -> describe(c.register(new Own(SelectorProvider.provider()), 1, "b"));
            case "invalid" -> describe(c.register(s, 16, "b"));
            case "keyFor" -> describe(c.keyFor(s));
            case "isRegistered" -> String.valueOf(c.isRegistered());
            default -> String.valueOf(c.isOpen());
        });
        var during = other.settle();
        var open = c.isOpen();
        s.release.countDown();
        System.out.println("during register, " + what + ": " + during + " " + open + ", " + task.join()
                + ", " + other.join() + ", " + describe(made[0]) + " " + c.isRegistered());
    }

    static void duringUpdate() throws Exception {
        var c = channel(SelectorProvider.provider(), false);
        var s = new Own(SelectorProvider.provider());
        var key = (Key) c.register(s, 1, "a");
        key.entered = new CountDownLatch(1);
        key.release = new CountDownLatch(1);
        var task = new Task(() -> c.register(s, 4) == key);
        key.entered.await();
        var closer = new Task(() -> { c.close(); return "closed"; });
        var during = closer.settle();
        var lookup = new Task(() -> c.keyFor(s) == key);
        during += " " + lookup.settle();
        key.release.countDown();
        System.out.println("during update: " + during + ", " + task.join() + ", " + closer.join()
                + " " + lookup.join() + " " + key.isValid());
    }

    // The selector deregisters one key while `close` waits to cancel it. The other keys must
    // still be cancelled, whichever place that key has among them.
    static void deregisterDuringClose(int held) throws Exception {
        var c = channel(SelectorProvider.provider(), false);
        var selectors = new Own[3];
        var keys = new SelectionKey[3];
        for (int i = 0; i < 3; i++) {
            selectors[i] = new Own(SelectorProvider.provider());
            keys[i] = c.register(selectors[i], 1);
        }
        Task closer;
        String during;
        synchronized (selectors[held].retired()) {
            closer = new Task(() -> { c.close(); return "closed"; });
            during = closer.settle();
            var late = new Task(() -> describe(c.register(new Own(SelectorProvider.provider()), 1, "late")));
            during += ", " + late.settle() + " " + late.out;
            // `close` holds no lock of the channel while it waits to cancel.
            int next = (held + 1) % 3;
            var lookup = new Task(() -> c.isRegistered() + " " + (c.keyFor(selectors[next]) == keys[next]));
            during += ", " + lookup.settle() + " " + lookup.out;
            selectors[held].drop(keys[held]);
        }
        System.out.println("held " + held + ": " + during + ", " + closer.join() + " " + keys[0].isValid()
                + " " + keys[1].isValid() + " " + keys[2].isValid());
    }

    static void builtin() throws Exception {
        for (boolean closed : new boolean[]{false, true}) {
            for (SelectorProvider provider : new SelectorProvider[]{SelectorProvider.provider(), null}) {
                var c = channel(provider, false);
                var s = Selector.open();
                if (closed) s.close();
                System.out.println("own channel " + closed + ": " + attempt(() -> c.register(s, 1)) + " "
                        + c.isRegistered());
                s.close();
            }
        }
        try (var listener = ServerSocketChannel.open(); var second = ServerSocketChannel.open()) {
            listener.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            listener.configureBlocking(false);
            second.configureBlocking(false);
            log.setLength(0);
            current = new Channel_(SelectorProvider.provider());
            System.out.println("own selector: " + attempt(() -> listener.register(new Bare(), 16)) + log);
            var s = Selector.open();
            var waiter = new Task(() -> s.select());
            Thread.sleep(50);
            var key = listener.register(s, 16, "during");
            System.out.println("during a wait: " + key.attachment() + " " + waiter.thread.isAlive());
            s.wakeup();
            System.out.println(waiter.join());
            try (var peer = SocketChannel.open()) {
                peer.connect(listener.getLocalAddress());
                var closer = new Task[1];
                var out = attempt(() -> s.select(ready -> {
                    closer[0] = new Task(() -> { s.close(); return "closed"; });
                    System.out.println("closer " + attempt(closer[0]::settle) + " " + s.isOpen() + " "
                            + ready.isValid());
                    System.out.println(attempt(() -> listener.register(s, 0, "closing") == ready) + " "
                            + ready.attachment());
                    System.out.println(attempt(() -> listener.register(s, 16) == ready) + " "
                            + ready.attachment());
                    System.out.println(attempt(() -> second.register(s, 16)));
                }));
                System.out.println(out + " " + closer[0].join() + " " + key.isValid() + " " + listener.isRegistered());
            }
        }
    }

    // Keys that break the contract of a selector's `register`: null, one that is no
    // AbstractSelectionKey, one shared by two channels, and one handed out twice.
    static void oddKeys() throws Exception {
        var provider = SelectorProvider.provider();

        var c = channel(provider, false);
        var s = new Own(provider);
        s.behave = "null";
        System.out.println("null: " + c.register(s, 1) + " " + c.isRegistered() + " " + c.keyFor(s) + " "
                + c.keyFor(null));
        System.out.println("null again: " + attempt(() -> c.register(s, 1)));
        var other = new Own(provider);
        var beside = c.register(other, 1);
        var found = c.keyFor(other) == beside;
        other.drop(beside);
        var after = c.register(other, 1);
        c.close();
        System.out.println("beside null: " + found + " " + c.isRegistered() + " " + after.isValid());

        var closed = channel(provider, false);
        var closing = new Own(provider);
        closing.behave = "nullClose";
        System.out.println("null and closed: " + closed.register(closing, 1) + " " + closed.isOpen() + " "
                + closed.isRegistered());

        var f = channel(provider, false);
        var giving = new Own(provider);
        var foreign = new Foreign();
        giving.behave = "given";
        giving.given = foreign;
        System.out.println("foreign: " + (f.register(giving, 1) == foreign) + " " + f.isRegistered() + " "
                + f.keyFor(giving) + " " + (f.keyFor(null) == foreign));
        System.out.println("foreign again: " + (f.register(giving, 1) == foreign));
        System.out.println("foreign blocking: " + attempt(() -> f.configureBlocking(true).isBlocking()));
        f.close();
        System.out.println("foreign closed: " + foreign.cancels + " " + f.isRegistered());

        var one = channel(provider, false);
        var two = channel(provider, false);
        var first = new Own(provider);
        var sharing = new Own(provider);
        var kept = one.register(first, 1);
        var shared = new Key(one, sharing, 1);
        sharing.behave = "given";
        sharing.given = shared;
        one.register(sharing, 1);
        two.register(sharing, 1);
        System.out.println("shared: " + (one.keyFor(first) == kept) + " " + (one.keyFor(sharing) == shared)
                + " " + (two.keyFor(sharing) == shared));
        sharing.drop(shared);
        System.out.println("shared dropped: " + one.isRegistered() + " " + one.keyFor(sharing) + " "
                + two.isRegistered() + " " + (two.keyFor(sharing) == shared) + " " + shared.isValid());
        one.close();
        System.out.println("shared closed: " + kept.isValid() + " " + shared.isValid());

        var t = channel(provider, false);
        var repeating = new Own(provider);
        var nameless = new Key(t, null, 1);
        repeating.behave = "given";
        repeating.given = nameless;
        t.register(repeating, 1);
        t.register(repeating, 1);
        System.out.println("twice: " + t.keyFor(repeating) + " " + t.isRegistered() + " "
                + (t.keyFor(null) == nameless));
        repeating.drop(nameless);
        System.out.println("twice, dropped once: " + t.isRegistered() + " " + t.keyFor(null));

        var d = channel(provider, false);
        var dropping = new Own(provider);
        var dropped = d.register(dropping, 1);
        dropping.drop(dropped);
        System.out.println("dropped: " + d.isRegistered() + " " + d.keyFor(dropping) + " " + dropped.isValid());
        dropping.drop(dropped);
        dropping.drop(new Key(channel(provider, false), dropping, 1));

        // The selector deregisters another key of the channel while its `register` runs.
        var e = channel(provider, false);
        var old = new Own(provider);
        var adding = new Own(provider);
        var gone = e.register(old, 1);
        adding.behave = "drop";
        adding.drops = () -> old.drop(gone);
        var added = e.register(adding, 1);
        System.out.println("dropped while adding: " + e.keyFor(old) + " " + (e.keyFor(adding) == added));
    }

    // Another thread closes the channel while `register` adds a key that is no AbstractSelectionKey.
    static void foreignKeyDuringClose() throws Exception {
        var c = channel(SelectorProvider.provider(), false);
        var s = new Own(SelectorProvider.provider());
        var foreign = new Foreign();
        s.behave = "given";
        s.given = foreign;
        s.entered = new CountDownLatch(1);
        s.release = new CountDownLatch(1);
        var task = new Task(() -> c.register(s, 1) == foreign);
        s.entered.await();
        var closer = new Task(() -> { c.close(); return "closed"; });
        var during = closer.settle();
        s.release.countDown();
        System.out.println("foreign key closed while added: " + during + " " + task.join() + " " + closer.join()
                + " " + foreign.cancels);
    }

    public static void main(String[] args) throws Exception {
        matrix();
        again();
        ownRegister();
        for (String what : new String[]{"plain", "invalid", "closedBefore", "null", "existing", "close",
                "closeSelector", "setBlocking", "registerSame"}) {
            waitingForMode(what);
        }
        for (String what : new String[]{"close", "configure", "register", "invalid", "isOpen", "keyFor",
                "isRegistered"}) {
            duringRegister(what);
        }
        duringUpdate();
        for (int held = 0; held < 3; held++) deregisterDuringClose(held);
        builtin();
        oddKeys();
        foreignKeyDuringClose();
    }
}
