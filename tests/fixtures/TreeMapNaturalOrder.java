import java.util.*;
import java.util.function.*;

// Which key's compareTo a TreeMap or TreeSet in its natural order calls, with which argument, how
// often and in which order, for every method that compares keys, and what comes of keys that can't be
// compared. The keys go in level by level, so no insertion rotates and the JVM's tree has the same
// shape. Integer, Long and String keys can't record a call, so a key of another class is what shows
// a call on the argument, and their own results and exceptions are printed.

public class TreeMapNaturalOrder {
    static final StringBuilder log = new StringBuilder();
    static boolean logging;

    static class Key implements Comparable<Object> {
        final int v;
        Key(int v) { this.v = v; }
        public int compareTo(Object o) {
            if (logging) log.append(' ').append(this).append('.').append(o);
            return Integer.compare(v, value(o));
        }
        public String toString() { return "k" + v; }
    }

    static final class Sub extends Key {
        Sub(int v) { super(v); }
        @Override public int compareTo(Object o) {
            if (logging) log.append(" sub");
            return super.compareTo(o);
        }
        public String toString() { return "s" + v; }
    }

    static int value(Object o) {
        return o instanceof Key k ? k.v : o instanceof Number n ? n.intValue() : Integer.parseInt((String) o);
    }

    static final int[] LEVELS = {80, 40, 120, 20, 60, 100, 140, 10, 30, 50, 70, 90, 110, 130, 150};

    static void run(String label, Supplier<Object> s) {
        log.setLength(0);
        logging = true;
        String out;
        try {
            out = String.valueOf(s.get());
        } catch (RuntimeException | Error e) {
            out = e.getClass().getSimpleName();
        }
        logging = false;
        System.out.println(label + ": " + out + (log.length() == 0 ? "" : " |" + log));
    }

    // Every method that compares keys, on a map with the keys of LEVELS and a probe.
    @SuppressWarnings("unchecked")
    static void methods(String name, Supplier<TreeMap<Object, String>> make, Object probe) {
        Map<String, Function<TreeMap<Object, String>, Object>> ops = new LinkedHashMap<>();
        ops.put("get", m -> m.get(probe));
        ops.put("getOrDefault", m -> m.getOrDefault(probe, "d"));
        ops.put("containsKey", m -> m.containsKey(probe));
        ops.put("put", m -> m.put(probe, "x"));
        ops.put("putIfAbsent", m -> m.putIfAbsent(probe, "x"));
        ops.put("replace", m -> m.replace(probe, "x"));
        ops.put("replace3", m -> m.replace(probe, "v80", "x"));
        ops.put("remove", m -> m.remove(probe));
        ops.put("remove2", m -> m.remove(probe, "v80"));
        ops.put("computeIfAbsent", m -> m.computeIfAbsent(probe, k -> "x"));
        ops.put("computeIfPresent", m -> m.computeIfPresent(probe, (k, v) -> "x"));
        ops.put("compute", m -> m.compute(probe, (k, v) -> "x"));
        ops.put("merge", m -> m.merge(probe, "x", (a, b) -> a + b));
        ops.put("lowerKey", m -> m.lowerKey(probe));
        ops.put("lowerEntry", m -> m.lowerEntry(probe));
        ops.put("floorKey", m -> m.floorKey(probe));
        ops.put("floorEntry", m -> m.floorEntry(probe));
        ops.put("ceilingKey", m -> m.ceilingKey(probe));
        ops.put("ceilingEntry", m -> m.ceilingEntry(probe));
        ops.put("higherKey", m -> m.higherKey(probe));
        ops.put("higherEntry", m -> m.higherEntry(probe));
        ops.put("headMap", m -> m.headMap(probe).size());
        ops.put("headMap incl", m -> m.headMap(probe, true).size());
        ops.put("tailMap", m -> m.tailMap(probe).size());
        ops.put("tailMap excl", m -> m.tailMap(probe, false).size());
        ops.put("subMap from", m -> m.subMap(probe, m.lastKey()).size());
        ops.put("subMap to", m -> m.subMap(m.firstKey(), probe).size());
        ops.put("entry contains", m -> m.entrySet().contains(new AbstractMap.SimpleEntry<>(probe, "v80")));
        ops.put("entry remove", m -> m.entrySet().remove(new AbstractMap.SimpleEntry<>(probe, "v80")));
        ops.put("keySet contains", m -> m.keySet().contains(probe));
        ops.put("keySet remove", m -> m.keySet().remove(probe));
        ops.put("keySet lower", m -> m.navigableKeySet().lower(probe));
        ops.put("keySet floor", m -> m.navigableKeySet().floor(probe));
        ops.put("keySet ceiling", m -> m.navigableKeySet().ceiling(probe));
        ops.put("keySet higher", m -> m.navigableKeySet().higher(probe));
        ops.put("descending get", m -> m.descendingMap().get(probe));
        ops.put("descending floorKey", m -> m.descendingMap().floorKey(probe));
        ops.put("descending higherKey", m -> m.descendingMap().higherKey(probe));
        ops.put("view get", m -> m.subMap(m.firstKey(), true, m.lastKey(), true).get(probe));
        ops.put("view containsKey", m -> m.subMap(m.firstKey(), true, m.lastKey(), true).containsKey(probe));
        ops.put("view put", m -> m.subMap(m.firstKey(), true, m.lastKey(), true).put(probe, "x"));
        ops.put("view remove", m -> m.subMap(m.firstKey(), true, m.lastKey(), true).remove(probe));
        ops.put("view floorKey", m -> m.subMap(m.firstKey(), true, m.lastKey(), true).floorKey(probe));
        ops.put("view ceilingKey", m -> m.subMap(m.firstKey(), true, m.lastKey(), true).ceilingKey(probe));
        ops.forEach((op, body) -> {
            logging = false;
            TreeMap<Object, String> m = make.get();
            run(name + " " + probe + " " + op, () -> body.apply(m) + " " + m.size());
        });
    }

    static Supplier<TreeMap<Object, String>> filled(Supplier<TreeMap<Object, String>> empty, IntFunction<Object> key) {
        return () -> {
            TreeMap<Object, String> m = empty.get();
            for (int v : LEVELS) m.put(key.apply(v), "v" + v);
            return m;
        };
    }

    // Keys of one class that records nothing, with probes of that class and of others.
    static void kind(String name, IntFunction<Object> key) {
        Supplier<TreeMap<Object, String>> natural = filled(TreeMap::new, key);
        for (int v : new int[] {80, 10, 150, 65, 5, 155, 1000}) {
            methods(name, natural, key.apply(v));
        }
        // A key of another class: its compareTo, or the stored key's, is asked about the other.
        methods(name, natural, new Key(65));
        for (Object odd : new Object[] {null, 65, 65L, "65", new StringBuilder("65")}) {
            String label = name + " odd " + (odd == null ? "null" : odd.getClass().getSimpleName());
            run(label + " get", () -> natural.get().get(odd));
            run(label + " put", () -> natural.get().put(odd, "x"));
            run(label + " floorKey", () -> natural.get().floorKey(odd));
            run(label + " headMap", () -> natural.get().headMap(odd).size());
            run(label + " first put", () -> new TreeMap<>().put(odd, "x"));
            run(label + " empty get", () -> new TreeMap<>().get(odd));
        }
        Object plain = new Object() {
            public String toString() { return "object"; }
        };
        run(name + " plain get", () -> natural.get().get(plain));
        run(name + " plain put", () -> natural.get().put(plain, "x"));
        run(name + " plain floorKey", () -> natural.get().floorKey(plain));
        run(name + " plain first put", () -> new TreeMap<>().put(plain, "x"));
    }

    // A compareTo that throws at the nth call, or changes the map it's called from.
    static int calls;
    static int failAt;
    static Runnable during;

    static final class Acting implements Comparable<Acting> {
        final int v;
        Acting(int v) { this.v = v; }
        public int compareTo(Acting o) {
            if (logging) log.append(' ').append(v).append('.').append(o.v);
            if (++calls == failAt) {
                if (during == null) throw new IllegalStateException("boom");
                Runnable now = during;
                during = null;
                now.run();
            }
            return Integer.compare(v, o.v);
        }
        public String toString() { return "" + v; }
    }

    static TreeMap<Acting, String> acting() {
        failAt = 0;
        during = null;
        TreeMap<Acting, String> m = new TreeMap<>();
        for (int v : LEVELS) m.put(new Acting(v), "v" + v);
        calls = 0;
        return m;
    }

    static void acting(String op, Function<TreeMap<Acting, String>, Object> body) {
        for (int n = 1; n <= 5; n++) {
            var m = acting();
            failAt = n;
            run("throws " + op + " at " + n, () -> body.apply(m));
            failAt = 0;
            System.out.println("  " + m);
        }
        Map<String, Consumer<TreeMap<Acting, String>>> changes = new LinkedHashMap<>();
        changes.put("clears", m -> m.clear());
        changes.put("replaces", m -> m.replaceAll((k, v) -> v + "!"));
        changes.put("asks", m -> m.get(new Acting(10)));
        changes.forEach((what, change) -> {
            for (int n : new int[] {1, 3}) {
                // Left to TreeMapChangingDifferences: after a clear() here a put stores its key,
                // where the JVM's map stays empty, and a view's size() is 0.
                if (what.equals("clears") && (op.startsWith("put") || op.equals("headMap") && n == 3)) {
                    continue;
                }
                var m = acting();
                failAt = n;
                during = () -> change.accept(m);
                run(what + " " + op + " at " + n, () -> body.apply(m));
                failAt = 0;
                during = null;
                System.out.println("  " + m);
            }
        });
    }

    public static void main(String[] args) {
        Supplier<TreeMap<Object, String>> own = filled(TreeMap::new, Key::new);
        for (int v : new int[] {80, 10, 150, 65, 5, 155}) {
            methods("own", own, new Key(v));
        }
        methods("own", own, new Sub(65));
        methods("sub stored", filled(TreeMap::new, Sub::new), new Key(65));
        // Stored keys that are asked about a probe of another class.
        methods("own", own, 65);

        kind("Integer", v -> v);
        kind("Long", v -> (long) v);
        kind("String", v -> "" + (1000 + v));

        // A comparator the program gives is the one asked, the natural order's too.
        Map<String, Comparator<Object>> comparators = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        Comparator<Object> natural = (Comparator<Object>) (Comparator<?>) Comparator.naturalOrder();
        comparators.put("naturalOrder", natural);
        comparators.put("reverseOrder", Collections.reverseOrder());
        comparators.put("reversed given", Collections.reverseOrder((a, b) -> {
            if (logging) log.append(' ').append(a).append('~').append(b);
            return Integer.compare(value(a), value(b));
        }));
        comparators.forEach((name, order) -> {
            var keys = filled(() -> new TreeMap<>(order), Key::new);
            var integers = filled(() -> new TreeMap<>(order), v -> v);
            System.out.println(name + " comparator: " + (keys.get().comparator() == order)
                    + " " + (keys.get().descendingMap().comparator() == null));
            methods(name, keys, new Key(65));
            methods(name + " Integer", integers, 65);
            run(name + " null get", () -> integers.get().get(null));
            run(name + " String get", () -> integers.get().get("65"));
        });
        System.out.println("natural comparator: " + own.get().comparator());

        acting("get", m -> m.get(new Acting(65)));
        acting("containsKey", m -> m.containsKey(new Acting(30)));
        acting("floorKey", m -> m.floorKey(new Acting(65)));
        acting("higherKey", m -> m.higherKey(new Acting(60)));
        acting("headMap", m -> m.headMap(new Acting(65)).size());
        acting("put present", m -> m.put(new Acting(30), "x"));

        TreeSet<Key> set = new TreeSet<>();
        for (int v : LEVELS) set.add(new Key(v));
        run("set add", () -> set.add(new Key(65)));
        run("set contains", () -> set.contains(new Key(30)));
        run("set floor", () -> set.floor(new Key(35)));
        run("set higher", () -> set.higher(new Key(30)));
        run("set headSet", () -> set.headSet(new Key(35)).size());
        run("set remove", () -> set.remove(new Key(150)));
        run("copy of a map", () -> new TreeMap<>((Map<Key, String>) Map.of(new Key(2), "b")).size());
    }
}
