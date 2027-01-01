import java.io.IOException;
import java.nio.channels.*;
import java.nio.channels.spi.SelectorProvider;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

// A program's own selector shows what the default `select(Consumer)`, `select(Consumer, long)`
// and `selectNow(Consumer)` call, with which locks held. The order in which the action sees the keys
// is unspecified, so only the sorted names are printed. OpenJDK settles each line up to
// `differences`, whose lines are the listed differences and differ from OpenJDK's.
public class SelectorDefaults {
    static final StringBuilder log = new StringBuilder();
    static Own current;

    static void note(String s) {
        log.append(' ').append(s).append(Thread.holdsLock(current) ? "+selector" : "")
                .append(Thread.holdsLock(current.set) ? "+set" : "").append(';');
    }

    static final class Key extends SelectionKey {
        final String name;
        final int group;

        Key(String name, int group) {
            this.name = name;
            this.group = group;
        }

        public SelectableChannel channel() { return null; }
        public Selector selector() { return current; }
        public boolean isValid() { return false; }
        public void cancel() {}
        public int interestOps() { return 0; }
        public SelectionKey interestOps(int ops) { return this; }
        public int readyOps() { return 0; }
        @Override public boolean equals(Object o) { return o instanceof Key k && k.group == group; }
        @Override public int hashCode() { return group; }
        @Override public String toString() { return name; }
    }

    static final Key A = new Key("A", 1), B = new Key("B", 2), C = new Key("C", 3), OLD = new Key("old", 4);

    // A list behind a Set, so that it can hold a key twice.
    static final class Chosen extends AbstractSet<SelectionKey> {
        final List<SelectionKey> keys = new ArrayList<>();
        public int size() { return keys.size(); }
        public Iterator<SelectionKey> iterator() { return keys.iterator(); }
        public boolean add(SelectionKey key) { return keys.add(key); }
        int clears;
        boolean selected;
        // Only the removal of all keys before selecting is documented, so only that one is logged.
        public void clear() {
            if (!selected) note("clear");
            clears++;
            keys.clear();
        }
    }

    static class Own extends Selector {
        final Chosen set = new Chosen();
        boolean open = true, checks;
        List<Key> ready = Arrays.asList(A, B);
        // What the selection methods return: by default the number of keys they add.
        Integer answer;
        Runnable during = () -> {};
        IOException failure;

        private void check() { if (checks && !open) throw new ClosedSelectorException(); }
        public boolean isOpen() { note("isOpen"); return open; }
        public SelectorProvider provider() { note("provider"); return null; }
        public Set<SelectionKey> keys() { note("keys"); return set; }
        public Set<SelectionKey> selectedKeys() {
            note("selectedKeys");
            set.selected = false;
            check();
            return set;
        }
        private int fill() throws IOException {
            if (failure != null) throw failure;
            during.run();
            set.keys.addAll(ready);
            set.selected = true;
            return answer != null ? answer : ready.size();
        }
        public int selectNow() throws IOException { note("selectNow()"); return fill(); }
        public int select() throws IOException { note("select()"); return fill(); }
        public int select(long timeout) throws IOException { note("select(" + timeout + ")"); return fill(); }
        public Selector wakeup() { note("wakeup"); return this; }
        public void close() { note("close"); open = false; }
    }

    interface Method { int run(Own s, Consumer<SelectionKey> action) throws IOException; }

    static final Method[] METHODS = {
        (s, a) -> s.select(a),
        (s, a) -> s.select(a, 0),
        (s, a) -> s.select(a, 5),
        (s, a) -> s.select(a, -1),
        (s, a) -> s.selectNow(a),
    };
    static final String[] NAMES = {"select", "select 0", "select 5", "select -1", "selectNow"};

    static void run(String name, Consumer<Own> setup, BiConsumer<Own, SelectionKey> action, boolean none) {
        for (int i = 0; i < METHODS.length; i++) {
            var s = new Own();
            current = s;
            s.set.keys.add(OLD);
            setup.accept(s);
            log.setLength(0);
            var seen = new ArrayList<String>();
            Consumer<SelectionKey> a = none ? null : key -> {
                note("accept");
                seen.add(String.valueOf(key));
                action.accept(s, key);
            };
            String out;
            try { out = "returns " + METHODS[i].run(s, a); }
            catch (Exception e) { out = e.getClass().getSimpleName(); }
            // Which key comes first is unspecified: name them only when all were consumed.
            Collections.sort(seen);
            var names = seen.size() == 1 && s.ready.size() > 1 && s.ready.get(0) != s.ready.get(1)
                    ? "one" : seen.toString();
            System.out.println(name + " | " + NAMES[i] + ": " + out + " " + names + " |" + log);
        }
    }

    public static void main(String[] args) throws Exception {
        run("plain", s -> {}, (s, k) -> {}, false);
        run("nothing ready", s -> s.ready = List.of(), (s, k) -> {}, false);
        run("null action", s -> {}, null, true);
        run("null action, closed", s -> { s.open = false; s.checks = true; }, null, true);
        run("closed, the selector checks", s -> { s.open = false; s.checks = true; }, (s, k) -> {}, false);
        run("closed, no check", s -> s.open = false, (s, k) -> {}, false);
        run("closed, nothing ready", s -> { s.open = false; s.ready = List.of(); }, (s, k) -> {}, false);
        run("closes while selecting", s -> s.during = () -> s.open = false, (s, k) -> {}, false);
        run("select throws", s -> s.failure = new IOException(), (s, k) -> {}, false);
        run("action removes all", s -> {}, (s, k) -> s.set.keys.clear(), false);
        run("action removes one", s -> {}, (s, k) -> s.set.keys.remove(k == A ? B : A), false);
        run("action adds", s -> {}, (s, k) -> { s.ready = List.of(C, C); s.set.keys.add(C); }, false);
        run("action throws", s -> {}, (s, k) -> { throw new IllegalStateException(); }, false);
        run("action closes", s -> {}, (s, k) -> s.open = false, false);
        run("action closes and throws", s -> {}, (s, k) -> {
            s.open = false;
            throw new IllegalStateException();
        }, false);
        run("one key twice", s -> { s.ready = List.of(A, A); s.answer = 1; }, (s, k) -> {}, false);
        run("equal keys", s -> { s.ready = List.of(A, new Key("A2", 1)); s.answer = 1; }, (s, k) -> {}, false);

        // The default does not notice a selection from inside the action.
        var s = new Own();
        current = s;
        s.ready = List.of(A);
        int[] depth = {0};
        log.setLength(0);
        int outer = s.selectNow(key -> {
            note("accept " + depth[0]);
            if (depth[0]++ == 0) {
                try { note("nested " + s.select(inner -> note("inner " + inner), 3)); }
                catch (IOException e) { throw new AssertionError(e); }
            }
        });
        System.out.println("reentrant: " + outer + " |" + log);

        var overriding = new Own() {
            @Override public int select(Consumer<SelectionKey> action, long timeout) {
                note("override " + (action != null) + " " + timeout);
                return 42;
            }
        };
        current = overriding;
        overriding.ready = List.of(A);
        log.setLength(0);
        System.out.println("one argument: " + overriding.select(k -> {}) + " "
                + overriding.select((Consumer<SelectionKey>) null) + " |" + log);
        log.setLength(0);
        System.out.println("selectNow beside it: " + overriding.selectNow(k -> note("accept")) + " |" + log);

        differences();
    }

    static Own own(List<Key> ready, Integer answer) {
        var s = new Own();
        current = s;
        s.ready = ready;
        s.answer = answer;
        return s;
    }

    static void differences() throws IOException {
        // The result counts the keys the action ran for, whatever `select` returned.
        var s = own(List.of(A, B), 0);
        System.out.println("two keys, answer 0: " + s.selectNow(k -> {}) + " " + s.select(k -> {}, 5));
        s = own(List.of(), 7);
        System.out.println("no key, answer 7: " + s.selectNow(k -> {}) + " " + s.select(k -> {}, 5));

        // The selected-key set is left as the selection filled it.
        for (boolean now : new boolean[]{true, false}) {
            s = own(List.of(A, B), null);
            if (now) s.selectNow(k -> {});
            else s.select(k -> {}, 5);
            var left = new ArrayList<String>();
            for (var key : s.set) left.add(String.valueOf(key));
            Collections.sort(left);
            System.out.println("afterwards: " + left + " clears " + s.set.clears);
        }

        // A null in a program's own set reaches the action.
        for (boolean now : new boolean[]{true, false}) {
            s = own(Arrays.asList(A, null), null);
            var seen = new ArrayList<String>();
            Consumer<SelectionKey> action = k -> seen.add(String.valueOf(k));
            String out;
            try { out = "returns " + (now ? s.selectNow(action) : s.select(action, 5)); }
            catch (NullPointerException e) { out = "NullPointerException"; }
            Collections.sort(seen);
            System.out.println("a null key: " + out + " " + seen);
        }
    }
}
