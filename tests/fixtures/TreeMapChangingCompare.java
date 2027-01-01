import java.util.*;
import java.util.function.*;

// A comparator or compareTo that changes the map while a TreeMap or TreeSet call that changes it is
// comparing: at the first, second and last comparison of the call. One line a case: what it gave,
// size() and the entries. Every key listed is also found. Only cases that answer as on the JVM are
// here; TreeMapChangingDifferences has the rest.

public class TreeMapChangingCompare {
    static int calls;
    static int at;
    static boolean quiet = true;
    static Runnable change;

    static int hit(int a, int b) {
        if (!quiet && ++calls == at) {
            quiet = true;
            change.run();
            quiet = false;
        }
        return Integer.compare(a, b);
    }

    record Key(int v) implements Comparable<Key> {
        public int compareTo(Key o) { return hit(v, o.v); }
        public String toString() { return "" + v; }
    }

    static Key k(int v) { return new Key(v); }

    static final int[] LEVELS = {80, 40, 120, 20, 60, 100, 140, 10, 30, 50, 70, 90, 110, 130, 150};

    static TreeMap<Key, String> make(boolean natural) {
        TreeMap<Key, String> m = natural ? new TreeMap<>() : new TreeMap<>((a, b) -> hit(a.v, b.v));
        for (int v : LEVELS) m.put(k(v), "v" + v);
        m.put(k(70), null);
        return m;
    }

    static String state(TreeMap<Key, String> m) {
        var out = new StringBuilder("size " + m.size() + " [");
        for (var e : m.entrySet()) {
            int key = e.getKey().v;
            out.append(key);
            if (e.getValue() == null) out.append("=null");
            else if (!e.getValue().equals("v" + key)) out.append('=').append(e.getValue());
            if (!m.containsKey(e.getKey())) out.append("(lost)");
            out.append(' ');
        }
        return out.toString().trim() + "]";
    }

    // What a case does to the map at the chosen comparison.
    record Change(String name, boolean onlyInPlace, Consumer<TreeMap<Key, String>> run) {}

    static List<Change> changes(int key) {
        var list = new ArrayList<Change>();
        list.add(new Change("put 1", false, m -> m.put(k(1), "c")));
        list.add(new Change("put 200", false, m -> m.put(k(200), "c")));
        list.add(new Change("put below", false, m -> m.put(k(key - 1), "c")));
        list.add(new Change("put above", false, m -> m.put(k(key + 1), "c")));
        list.add(new Change("put itself", false, m -> { if (m.containsKey(k(key))) m.put(k(key), "c"); }));
        list.add(new Change("remove far", false, m -> m.remove(k(key < 80 ? 150 : 10))));
        list.add(new Change("remove root", false, m -> m.remove(k(80))));
        // Compared only for the calls that add and remove nothing.
        list.add(new Change("clear", true, TreeMap::clear));
        return list;
    }

    // inPlace: the call neither adds nor removes a key.
    record Call(String name, int key, boolean inPlace, Function<TreeMap<Key, String>, Object> run) {}

    static final List<Call> CALLS = new ArrayList<>();

    static void add(String name, int key, boolean inPlace, Function<TreeMap<Key, String>, Object> run) {
        CALLS.add(new Call(name, key, inPlace, run));
    }

    static void view(String name, int key, Function<TreeMap<Key, String>, Object> run) {
        CALLS.add(new Call(name, key, false, run));
    }

    static {
        for (int key : new int[] {65, 60, 40, 5, 155}) {
            add("put " + key, key, key == 60 || key == 40, m -> m.put(k(key), "x"));
        }
        for (int key : new int[] {65, 60, 70}) {
            boolean present = key != 65;
            add("putIfAbsent " + key, key, key == 60, m -> m.putIfAbsent(k(key), "x"));
            add("computeIfAbsent " + key, key, key == 60, m -> m.computeIfAbsent(k(key), q -> "x"));
            add("computeIfPresent " + key, key, present, m -> m.computeIfPresent(k(key), (q, v) -> "x"));
            add("computeIfPresent-remove " + key, key, key != 60, m -> m.computeIfPresent(k(key), (q, v) -> null));
            add("compute " + key, key, present, m -> m.compute(k(key), (q, v) -> "x"));
            add("compute-remove " + key, key, false, m -> m.compute(k(key), (q, v) -> null));
            add("merge " + key, key, present, m -> m.merge(k(key), "x", (a, b) -> a + b));
            add("merge-remove " + key, key, key == 70, m -> m.merge(k(key), "x", (a, b) -> null));
            add("replace " + key, key, true, m -> m.replace(k(key), "x"));
            add("replace3 " + key, key, true, m -> m.replace(k(key), key == 70 ? null : "v" + key, "x"));
        }
        for (int key : new int[] {65, 60, 40, 10}) {
            add("remove " + key, key, key == 65, m -> m.remove(k(key)));
        }
        add("remove pair 60", 60, false, m -> m.remove(k(60), "v60"));
        add("entrySet remove 60", 60, false, m -> m.entrySet().remove(Map.entry(k(60), "v60")));
        add("keySet remove 40", 40, false, m -> m.keySet().remove(k(40)));
        add("values remove 40", 40, false, m -> m.values().remove("v40"));
        add("putAll 65", 65, false, m -> {
            var source = new LinkedHashMap<Key, String>();
            source.put(k(65), "a");
            source.put(k(66), "b");
            m.putAll(source);
            return null;
        });
        views("sub", m -> m.subMap(k(35), true, k(115), false), 65, 60);
        views("head", m -> m.headMap(k(65), false), 25, 40);
        views("tail", m -> m.tailMap(k(75), true), 85, 100);
        views("desc", m -> m.descendingMap(), 65, 60);
        views("descsub", m -> m.descendingMap().subMap(k(115), true, k(35), false), 65, 60);
    }

    static void views(String name, Function<TreeMap<Key, String>, NavigableMap<Key, String>> view, int fresh, int present) {
        view(name + " put", fresh, m -> view.apply(m).put(k(fresh), "x"));
        view(name + " compute", fresh, m -> view.apply(m).compute(k(fresh), (q, v) -> "x"));
        view(name + " merge", fresh, m -> view.apply(m).merge(k(fresh), "x", (a, b) -> a + b));
        view(name + " remove", present, m -> view.apply(m).remove(k(present)));
        view(name + " pollFirst", present, m -> view.apply(m).pollFirstEntry());
        view(name + " pollLast", present, m -> view.apply(m).pollLastEntry());
        view(name + " keys pollFirst", present, m -> view.apply(m).navigableKeySet().pollFirst());
        view(name + " clear", present, m -> { view.apply(m).clear(); return null; });
        view(name + " removeAll", present, m -> view.apply(m).keySet().removeAll(List.of(k(present), k(1000))));
        view(name + " retainAll", present,
                m -> view.apply(m).values().retainAll(new HashSet<>(Arrays.asList("v" + present))));
        view(name + " removeIf", present, m -> view.apply(m).entrySet().removeIf(e -> e.getKey().v % 20 == 0));
        view(name + " size after", present, m -> {
            var v = view.apply(m);
            int first = v.size();
            quiet = true;
            var out = first + " " + v.size() + " " + v;
            quiet = false;
            return out;
        });
    }

    static String run(Supplier<Object> call) {
        try {
            return String.valueOf(call.get());
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    // The cases left to TreeMapChangingDifferences. Most are a clear() during a call by key, after
    // which the second search finds an empty map.
    static boolean differs(Call call, Change c, int point, int total) {
        return switch (c.name) {
            case "clear" -> call.name.matches("(put|putIfAbsent|computeIfAbsent|computeIfPresent|compute|merge"
                    + "|replace|replace3) 60|put 40|(compute|merge|merge-remove|replace3) 70");
            case "put 1" -> point > 1 && call.name.matches("head (pollFirst|keys pollFirst|clear|retainAll|size after)");
            case "put 200" -> point > 1 && call.name.equals("tail pollLast");
            case "put above" -> point == total && call.name.equals("putAll 65");
            case "remove root" -> point == total && call.name.matches("tail (put|compute|merge)");
            default -> false;
        };
    }

    static void cases(boolean natural, Call call) {
        quiet = true;
        var probe = make(natural);
        calls = 0;
        at = -1;
        quiet = false;
        run(() -> call.run.apply(probe));
        quiet = true;
        int total = calls;
        var points = new TreeSet<Integer>(List.of(1, 2, total));
        points.removeIf(p -> p < 1 || p > total);
        for (var c : changes(call.key)) {
            if (c.onlyInPlace && !call.inPlace) continue;
            for (int point : points) {
                if (differs(call, c, point, total)) continue;
                quiet = true;
                var m = make(natural);
                calls = 0;
                at = point;
                change = () -> c.run.accept(m);
                quiet = false;
                String out = run(() -> call.run.apply(m));
                quiet = true;
                System.out.println(call.name + ", " + c.name + " at " + point + ": " + out + " | " + state(m));
            }
        }
    }

    // The comparator removes a far key at the first comparison and throws at a later one, which
    // leaves what the removal left.
    static void thrown(String name, int point, Function<TreeMap<Key, String>, Object> call) {
        quiet = true;
        var m = make(false);
        calls = 0;
        at = 1;
        change = new Runnable() {
            @Override
            public void run() {
                if (calls == point) throw new IllegalStateException("boom");
                m.remove(k(150));
                at = point;
            }
        };
        quiet = false;
        String out;
        try {
            out = run(() -> call.apply(m));
        } finally {
            quiet = true;
        }
        System.out.println("remove then throw at " + point + ", " + name + ": " + out + " | " + state(m));
    }

    // A comparator that only reads the map it belongs to, during a poll of a view.
    static void reading(int point) {
        quiet = true;
        var m = make(false);
        calls = 0;
        at = point;
        change = () -> { m.higherKey(k(100)); m.lowerKey(k(20)); };
        quiet = false;
        String first = run(() -> m.subMap(k(35), true, k(115), false).pollFirstEntry());
        calls = 0;
        String last = run(() -> m.subMap(k(35), true, k(115), false).pollLastEntry());
        quiet = true;
        System.out.println("reading at " + point + ": " + first + " " + last + " | " + state(m));
    }

    public static void main(String[] args) {
        for (var call : CALLS) {
            cases(false, call);
        }
        for (var call : CALLS) {
            if (!call.name.matches("(sub|head|tail|desc|descsub) .*")) {
                System.out.println("natural order");
                cases(true, call);
            }
        }
        for (int point : new int[] {2, 3}) {
            thrown("put 65", point, m -> m.put(k(65), "x"));
            thrown("remove 60", point, m -> m.remove(k(60)));
            thrown("merge 60", point, m -> m.merge(k(60), "x", (a, b) -> a + b));
            thrown("entrySet remove 60", point, m -> m.entrySet().remove(Map.entry(k(60), "v60")));
        }
        for (int point = 1; point <= 6; point++) {
            reading(point);
        }
    }
}
