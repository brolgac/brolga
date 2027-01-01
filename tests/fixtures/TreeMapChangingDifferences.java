import java.util.*;
import java.util.function.*;

// Changes during a comparison under which this TreeMap answers otherwise than the JVM's. A call that
// writes searches once more after a change and throws ConcurrentModificationException after a
// second one. The map stays whole. TreeMapChangingDifferences.expected has the lines.

public class TreeMapChangingDifferences {
    static int calls;
    static int at;
    static boolean quiet = true;
    static Runnable change;

    // A comparator that runs the change at the comparison numbered at, and no change for the
    // comparisons the change makes itself.
    static TreeMap<Integer, String> make(int... keys) {
        var m = new TreeMap<Integer, String>((a, b) -> {
            if (!quiet && ++calls == at) {
                quiet = true;
                change.run();
                quiet = false;
            }
            return Integer.compare(a, b);
        });
        for (int key : keys) m.put(key, "v" + key);
        return m;
    }

    static final int[] LEVELS = {80, 40, 120, 20, 60, 100, 140};

    static String call(Supplier<Object> call) {
        try {
            return String.valueOf(call.get());
        } catch (ConcurrentModificationException e) {
            return "CME";
        }
    }

    // size() and the entries, which get() must all find, in rising order.
    static String state(TreeMap<Integer, String> m) {
        var out = new StringBuilder(m.size() + " {");
        int seen = 0;
        int last = -1;
        for (var e : m.entrySet()) {
            out.append(seen++ == 0 ? "" : ", ").append(e.getKey()).append('=').append(e.getValue());
            if (e.getKey() <= last) out.append(" (unsorted)");
            if (!m.containsKey(e.getKey())) out.append(" (lost)");
            last = e.getKey();
        }
        if (seen != m.size()) out.append(" (holds ").append(seen).append(')');
        return out.append('}').toString();
    }

    static void once(String label, int[] keys, int point, Consumer<TreeMap<Integer, String>> during,
            Function<TreeMap<Integer, String>, Object> run) {
        quiet = true;
        var m = make(keys);
        calls = 0;
        at = point;
        change = () -> during.accept(m);
        quiet = false;
        String out = call(() -> run.apply(m));
        quiet = true;
        System.out.println(label + ": " + out + ", " + state(m));
    }

    // Every comparison of the call adds a key above the others, so no search runs on a map that
    // stays as it is.
    static void always(String label, Function<TreeMap<Integer, String>, Object> run) {
        quiet = true;
        var m = make(LEVELS);
        int[] next = {1000};
        calls = 0;
        at = 1;
        change = () -> {
            m.put(next[0]++, "n");
            at = calls + 1;
        };
        quiet = false;
        String out = call(() -> run.apply(m));
        quiet = true;
        m.tailMap(1000, true).clear();
        System.out.println("always, " + label + ": " + out + ", " + state(m));
    }

    static final class Acting implements Comparable<Acting> {
        final int v;

        Acting(int v) {
            this.v = v;
        }

        public int compareTo(Acting o) {
            return hit(v, o.v);
        }

        public String toString() {
            return "" + v;
        }
    }

    static int hit(int a, int b) {
        if (!quiet && ++calls == at) {
            quiet = true;
            change.run();
            quiet = false;
        }
        return Integer.compare(a, b);
    }

    static Acting k(int v) {
        return new Acting(v);
    }

    // The map TreeMapChangingCompare uses, in the keys' natural order or a comparator's.
    static TreeMap<Acting, String> wide(boolean natural) {
        var m = natural ? new TreeMap<Acting, String>() : new TreeMap<Acting, String>((a, b) -> hit(a.v, b.v));
        for (int key : LEVELS) m.put(k(key), "v" + key);
        for (int key = 10; key <= 150; key += 20) m.put(k(key), key == 70 ? null : "v" + key);
        return m;
    }

    // size() and the entries, a value only where it isn't the key's own.
    static String keys(TreeMap<Acting, String> m) {
        var out = new StringBuilder("size " + m.size() + " [");
        for (var e : m.entrySet()) {
            int key = e.getKey().v;
            out.append(out.charAt(out.length() - 1) == '[' ? "" : " ").append(key);
            if (e.getValue() == null) out.append("=null");
            else if (!e.getValue().equals("v" + key)) out.append('=').append(e.getValue());
            if (!m.containsKey(e.getKey())) out.append("(lost)");
        }
        return out.append(']').toString();
    }

    static String changed(TreeMap<Acting, String> m, int point, Runnable during,
            Supplier<Object> run) {
        calls = 0;
        at = point;
        change = during;
        quiet = false;
        String out = call(run);
        quiet = true;
        return out + ", " + keys(m);
    }

    // clear() at each comparison of a call by key, up to the one that finds the key. The second
    // search finds an empty map, and the call goes on in it. One line where all of them agree.
    static void cleared(String label, int key, int found, BiFunction<TreeMap<Acting, String>, Acting, Object> run) {
        var seen = new LinkedHashSet<String>();
        for (boolean natural : new boolean[] {false, true}) {
            for (int point = 1; point <= found; point++) {
                quiet = true;
                var m = wide(natural);
                seen.add(changed(m, point, m::clear, () -> run.apply(m, k(key))));
            }
        }
        System.out.println("cleared during " + label + " " + key + ": " + String.join(" / ", seen));
    }

    static void viewed(String label, int point, Consumer<TreeMap<Acting, String>> during,
            Function<TreeMap<Acting, String>, Object> run) {
        quiet = true;
        var m = wide(false);
        System.out.println(label + " at " + point + ": " + changed(m, point, () -> during.accept(m), () -> run.apply(m)));
    }

    static NavigableMap<Integer, String> sub(TreeMap<Integer, String> m) {
        return m.subMap(30, true, 110, false);
    }

    public static void main(String[] args) {
        // The second search works on the changed map, where the key may be gone.
        once("put of a removed key", LEVELS, 3, m -> m.remove(60), m -> m.put(60, "x"));
        once("remove of a removed key", LEVELS, 3, m -> m.remove(60), m -> m.remove(60));
        once("remove of a removed root", LEVELS, 1, m -> m.remove(80), m -> m.remove(80));
        once("entrySet remove of a removed entry", LEVELS, 3, m -> m.remove(60),
                m -> m.entrySet().remove(Map.entry(60, "v60")));
        once("put beside a removed key", LEVELS, 3, m -> m.remove(40), m -> m.put(50, "x"));
        once("put over a key whose predecessor is removed", LEVELS, 3, m -> m.remove(40), m -> m.put(60, "x"));
        once("set range clear", LEVELS, 6, m -> m.remove(40), m -> {
            m.subMap(20, true, 60, false).clear();
            return m.keySet();
        });
        // After clear() the second search finds an empty map, and the call goes on in it.
        once("put during clear", LEVELS, 2, TreeMap::clear, m -> m.put(50, "x"));
        once("put of a present key during clear", LEVELS, 2, TreeMap::clear, m -> m.put(60, "x"));
        once("compute during clear", LEVELS, 2, TreeMap::clear, m -> m.compute(50, (k, v) -> "x"));
        once("remove during clear and put", LEVELS, 2, m -> { m.clear(); m.put(5, "c"); }, m -> m.remove(60));
        once("view size during clear", LEVELS, 3, TreeMap::clear, m -> sub(m).size());
        once("put beside the only key, removed", new int[] {80}, 1, m -> m.remove(80), m -> m.put(90, "x"));
        // The comparison of the first key with itself puts another.
        once("first put", new int[] {}, 1, m -> m.put(7, "c"), m -> m.put(5, "x"));
        once("first put of the same key", new int[] {}, 1, m -> m.put(5, "c"), m -> m.put(5, "x"));

        always("put new", m -> m.put(65, "x"));
        always("put present", m -> m.put(60, "x"));
        always("putIfAbsent", m -> m.putIfAbsent(65, "x"));
        always("computeIfAbsent", m -> m.computeIfAbsent(65, k -> "x"));
        always("computeIfPresent", m -> m.computeIfPresent(60, (k, v) -> "x"));
        always("compute", m -> m.compute(65, (k, v) -> "x"));
        always("merge", m -> m.merge(60, "x", (a, b) -> a + b));
        always("replace", m -> m.replace(60, "x"));
        always("replace of a value", m -> m.replace(60, "v60", "x"));
        always("remove", m -> m.remove(60));
        always("remove of a pair", m -> m.remove(60, "v60"));
        always("entrySet contains", m -> m.entrySet().contains(Map.entry(60, "v60")));
        always("entrySet remove", m -> m.entrySet().remove(Map.entry(60, "v60")));
        always("keySet remove", m -> m.keySet().remove(60));
        always("putAll", m -> {
            m.putAll(Map.of(65, "x"));
            return null;
        });
        always("view put", m -> sub(m).put(65, "x"));
        always("view remove", m -> sub(m).remove(60));
        always("view size", m -> sub(m).size());
        always("view iterator", m -> sub(m).entrySet().iterator().next());
        always("view clear", m -> {
            sub(m).clear();
            return null;
        });
        always("view removeAll", m -> sub(m).keySet().removeAll(List.of(60)));
        always("view retainAll", m -> sub(m).keySet().retainAll(List.of(60)));
        always("view removeIf", m -> sub(m).keySet().removeIf(k -> k == 60));
        always("view values remove", m -> sub(m).values().remove("v60"));
        always("view pollFirst", m -> sub(m).pollFirstEntry());
        always("view pollLast", m -> sub(m).pollLastEntry());
        always("descending view pollFirst", m -> sub(m).descendingMap().pollFirstEntry());

        // These two at the comparisons TreeMapNaturalOrder counts, which leaves them to this fixture.
        for (int point : new int[] {1, 3}) {
            quiet = true;
            var m = wide(true);
            System.out.println("natural order, put during clear at " + point + ": "
                    + changed(m, point, m::clear, () -> m.put(k(30), "x")));
        }
        quiet = true;
        var viewedSize = wide(true);
        System.out.println("natural order, view size during clear: "
                + changed(viewedSize, 3, viewedSize::clear, () -> viewedSize.headMap(k(65)).size()));

        cleared("put", 60, 3, (m, key) -> m.put(key, "x"));
        cleared("put", 40, 2, (m, key) -> m.put(key, "x"));
        cleared("putIfAbsent", 60, 3, (m, key) -> m.putIfAbsent(key, "x"));
        cleared("computeIfAbsent", 60, 3, (m, key) -> m.computeIfAbsent(key, q -> "x"));
        cleared("computeIfPresent", 60, 3, (m, key) -> m.computeIfPresent(key, (q, v) -> "x"));
        cleared("compute", 60, 3, (m, key) -> m.compute(key, (q, v) -> "x"));
        cleared("merge", 60, 3, (m, key) -> m.merge(key, "x", (a, b) -> a + b));
        cleared("replace", 60, 3, (m, key) -> m.replace(key, "x"));
        cleared("replace of a value", 60, 3, (m, key) -> m.replace(key, "v60", "x"));
        cleared("compute", 70, 4, (m, key) -> m.compute(key, (q, v) -> "x"));
        cleared("merge", 70, 4, (m, key) -> m.merge(key, "x", (a, b) -> a + b));
        cleared("merge to nothing", 70, 4, (m, key) -> m.merge(key, "x", (a, b) -> null));
        cleared("replace of a value", 70, 4, (m, key) -> m.replace(key, null, "x"));

        // A key put below the others, or above them, while a view's end is looked for.
        Consumer<TreeMap<Acting, String>> low = m -> m.put(k(1), "c");
        Function<TreeMap<Acting, String>, NavigableMap<Acting, String>> head = m -> m.headMap(k(65), false);
        viewed("head pollFirst, put 1", 2, low, m -> head.apply(m).pollFirstEntry());
        viewed("head keys pollFirst, put 1", 2, low, m -> head.apply(m).navigableKeySet().pollFirst());
        for (int point : new int[] {2, 6}) {
            viewed("head clear, put 1", point, low, m -> {
                head.apply(m).clear();
                return null;
            });
            viewed("head retainAll, put 1", point, low, m -> head.apply(m).values().retainAll(Set.of("v40")));
            viewed("head size, put 1", point, low, m -> head.apply(m).size());
        }
        viewed("tail pollLast, put 200", 2, m -> m.put(k(200), "c"), m -> m.tailMap(k(75), true).pollLastEntry());
        // The root goes while a key is put into a view.
        Consumer<TreeMap<Acting, String>> root = m -> m.remove(k(80));
        viewed("tail put, remove root", 6, root, m -> m.tailMap(k(75), true).put(k(85), "x"));
        viewed("tail compute, remove root", 6, root, m -> m.tailMap(k(75), true).compute(k(85), (q, v) -> "x"));
        viewed("tail merge, remove root", 6, root, m -> m.tailMap(k(75), true).merge(k(85), "x", (a, b) -> a + b));
        // The comparison for one key of putAll puts the next one.
        viewed("putAll, put above", 9, m -> m.put(k(66), "c"), m -> {
            var source = new LinkedHashMap<Acting, String>();
            source.put(k(65), "a");
            source.put(k(66), "b");
            m.putAll(source);
            return null;
        });

        var set = new TreeSet<Integer>((a, b) -> {
            if (!quiet && ++calls == at) {
                quiet = true;
                change.run();
                quiet = false;
            }
            return Integer.compare(a, b);
        });
        quiet = true;
        for (int key : LEVELS) set.add(key);
        int[] next = {1000};
        change = () -> {
            set.add(next[0]++);
            at = calls + 1;
        };
        calls = 0;
        at = 1;
        quiet = false;
        String added = call(() -> set.add(65));
        at = calls + 1;
        String removed = call(() -> set.remove(60));
        quiet = true;
        set.tailSet(1000, true).clear();
        System.out.println("always, set add and remove: " + added + " " + removed + ", " + set);
    }
}
