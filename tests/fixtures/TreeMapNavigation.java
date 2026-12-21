import java.util.*;
import java.util.function.*;

/**
 * Every navigation method of TreeMap, TreeSet and their bounded and descending views, over seeded random
 * trees and probe keys inside and outside the bounds. Each line is one method's results folded into a
 * hash, so a line that differs names the method and the kind of view.
 */
public class TreeMapNavigation {
    static final String[] OPS = {"lowerKey", "floorKey", "ceilingKey", "higherKey", "lowerEntry", "floorEntry",
            "ceilingEntry", "higherEntry", "firstKey", "lastKey", "firstEntry", "lastEntry", "size", "walk",
            "set", "poll"};
    static final String[] KINDS = {"map", "head", "tail", "sub", "descending", "nested"};
    static final String[] ORDERS = {"natural", "reversed", "extreme"};

    static final long[][][] hash = new long[ORDERS.length][KINDS.length][OPS.length];

    static void fold(int order, int kind, int op, long value) {
        hash[order][kind][op] = hash[order][kind][op] * 1_000_003 + value;
    }

    static long code(Supplier<Object> call) {
        try {
            Object r = call.get();
            if (r == null) {
                return -1000;
            }
            if (r instanceof Map.Entry<?, ?> e) {
                return (Integer) e.getKey() * 1000L + (e.getValue() == null ? 999 : (Integer) e.getValue());
            }
            return (Integer) r;
        } catch (NoSuchElementException e) {
            return -2000;
        } catch (NullPointerException e) {
            return -3000;
        } catch (IllegalArgumentException e) {
            return -4000;
        }
    }

    static void probe(int order, int kind, NavigableMap<Integer, Integer> v, int key) {
        fold(order, kind, 0, code(() -> v.lowerKey(key)));
        fold(order, kind, 1, code(() -> v.floorKey(key)));
        fold(order, kind, 2, code(() -> v.ceilingKey(key)));
        fold(order, kind, 3, code(() -> v.higherKey(key)));
        fold(order, kind, 4, code(() -> v.lowerEntry(key)));
        fold(order, kind, 5, code(() -> v.floorEntry(key)));
        fold(order, kind, 6, code(() -> v.ceilingEntry(key)));
        fold(order, kind, 7, code(() -> v.higherEntry(key)));
        NavigableSet<Integer> s = v.navigableKeySet();
        fold(order, kind, 14, code(() -> s.lower(key)));
        fold(order, kind, 14, code(() -> s.floor(key)));
        fold(order, kind, 14, code(() -> s.ceiling(key)));
        fold(order, kind, 14, code(() -> s.higher(key)));
    }

    static void ends(int order, int kind, NavigableMap<Integer, Integer> v) {
        fold(order, kind, 8, code(v::firstKey));
        fold(order, kind, 9, code(v::lastKey));
        fold(order, kind, 10, code(v::firstEntry));
        fold(order, kind, 11, code(v::lastEntry));
        fold(order, kind, 12, v.size() * 2 + (v.isEmpty() ? 1 : 0));
        for (Map.Entry<Integer, Integer> e : v.entrySet()) {
            fold(order, kind, 13, e.getKey());
        }
        for (Integer k : v.descendingKeySet()) {
            fold(order, kind, 13, k);
        }
    }

    static NavigableMap<Integer, Integer> view(NavigableMap<Integer, Integer> m, int kind, int a, int b,
            boolean ai, boolean bi) {
        return switch (kind) {
            case 0 -> m;
            case 1 -> m.headMap(a, ai);
            case 2 -> m.tailMap(a, ai);
            case 3 -> m.subMap(a, ai, b, bi);
            case 4 -> m.descendingMap();
            default -> m.subMap(a, true, b, true).descendingMap().tailMap(b, bi).headMap(a, ai);
        };
    }

    static void random(int order, Comparator<Integer> comparator) {
        Random r = new Random(7 + order);
        for (int round = 0; round < 12; round++) {
            TreeMap<Integer, Integer> m = new TreeMap<>(comparator);
            int n = round == 0 ? 0 : r.nextInt(12);
            for (int i = 0; i < n; i++) {
                m.put(2 * r.nextInt(10), i % 4 == 3 ? null : i);
            }
            for (int kind = 0; kind < KINDS.length; kind++) {
                for (int pair = 0; pair < 3; pair++) {
                    int x = r.nextInt(22) - 1;
                    int y = pair == 0 ? x : r.nextInt(22) - 1;
                    // The lower bound in this map's order comes first.
                    boolean ordered = m.comparator() == null ? x <= y : m.comparator().compare(x, y) <= 0;
                    int a = ordered ? x : y;
                    int b = ordered ? y : x;
                    boolean ai = r.nextBoolean();
                    boolean bi = r.nextBoolean();
                    NavigableMap<Integer, Integer> v;
                    try {
                        v = view(m, kind, a, b, ai, bi);
                    } catch (IllegalArgumentException e) {
                        fold(order, kind, 12, -4000);
                        continue;
                    }
                    for (int p = 0; p < 3; p++) {
                        probe(order, kind, v, r.nextInt(24) - 2);
                    }
                    probe(order, kind, v, a);
                    probe(order, kind, v, b);
                    ends(order, kind, v);
                    // Polls run on a copy, so the next view still sees the whole tree.
                    TreeMap<Integer, Integer> copy = new TreeMap<>((SortedMap<Integer, Integer>) m);
                    NavigableMap<Integer, Integer> w = view(copy, kind, a, b, ai, bi);
                    fold(order, kind, 15, code(w::pollFirstEntry));
                    fold(order, kind, 15, code(w::pollLastEntry));
                    fold(order, kind, 15, copy.size() * 100 + w.size());
                }
            }
        }
    }

    static void show(String label, Supplier<Object> call) {
        try {
            System.out.println(label + ": " + call.get());
        } catch (RuntimeException e) {
            System.out.println(label + ": " + e.getClass().getSimpleName());
        }
    }

    static TreeMap<Integer, String> three() {
        TreeMap<Integer, String> m = new TreeMap<>();
        m.put(1, "a");
        m.put(2, null);
        m.put(3, "c");
        return m;
    }

    public static void main(String[] args) {
        TreeMap<Integer, String> m = three();
        NavigableMap<Integer, String> v = m.subMap(1, true, 3, true);
        show("view neighbours", () -> v.lowerKey(2) + " " + v.floorKey(2) + " " + v.ceilingKey(2) + " " + v.higherKey(2));
        show("view entries", () -> v.lowerEntry(3) + " " + v.floorEntry(2) + " " + v.higherEntry(3));
        show("empty subMap firstKey", () -> new TreeMap<Integer, Integer>().subMap(1, 2).firstKey());
        show("empty subMap lastKey", () -> new TreeMap<Integer, Integer>().subMap(1, 2).lastKey());
        show("empty range entries", () -> {
            NavigableMap<Integer, String> e = three().subMap(4, true, 9, true);
            return e.firstEntry() + " " + e.lastEntry() + " " + e.pollFirstEntry() + " " + e.pollLastEntry();
        });
        show("null value firstEntry", () -> three().tailMap(2, true).firstEntry());
        show("null value floorEntry", () -> three().floorEntry(2));
        show("null value pollFirstEntry", () -> {
            TreeMap<Integer, String> t = three();
            t.remove(1);
            return t.pollFirstEntry() + " " + t;
        });
        show("snapshot setValue", () -> three().firstEntry().setValue("z"));
        show("view lowerKey(null)", () -> three().headMap(3, false).lowerKey(null));
        show("descending lowerKey(null)", () -> three().descendingMap().lowerKey(null));
        show("empty map lowerKey(null)", () -> new TreeMap<Integer, Integer>().lowerKey(null));
        show("empty descending ceilingKey(null)", () -> new TreeMap<Integer, Integer>().descendingMap().ceilingKey(null));
        show("exclusive null bound", () -> {
            TreeMap<Integer, String> t = new TreeMap<>(Comparator.nullsFirst(Comparator.<Integer>naturalOrder()));
            t.put(null, "n");
            t.put(1, "a");
            NavigableMap<Integer, String> tail = t.tailMap(null, false);
            return tail.entrySet().contains(new AbstractMap.SimpleEntry<>((Integer) null, "n")) + " " + tail.containsKey(null)
                    + " " + tail.lowerKey(1) + " " + tail.firstKey() + " " + tail.size();
        });
        show("natural descending comparator", () -> three().descendingMap().comparator().compare(1, 2));
        show("natural descendingSet comparator", () -> new TreeSet<>(List.of(1, 2)).descendingSet().comparator().compare(2, 1));
        show("TreeSet view neighbours", () -> {
            NavigableSet<Integer> s = new TreeSet<>(List.of(1, 3, 5, 7)).subSet(3, true, 7, false);
            return s.lower(5) + " " + s.floor(9) + " " + s.ceiling(0) + " " + s.higher(5)
                    + " " + s.descendingSet().higher(5) + " " + s.descendingSet().first();
        });
        show("clone views are its own", () -> {
            TreeMap<Integer, String> original = three();
            original.navigableKeySet();
            original.keySet();
            original.values();
            original.entrySet();
            original.descendingMap().size();
            @SuppressWarnings("unchecked")
            TreeMap<Integer, String> copy = (TreeMap<Integer, String>) original.clone();
            copy.put(4, "d");
            String seen = copy.navigableKeySet() + " " + copy.keySet() + " " + copy.values() + " "
                    + copy.entrySet().size() + " " + copy.descendingKeySet();
            copy.navigableKeySet().clear();
            return seen + " original " + original;
        });

        // A comparator may answer with any negative or positive number, MIN_VALUE included.
        Comparator<Integer> extreme = (x, y) -> x < y ? Integer.MIN_VALUE : x > y ? Integer.MAX_VALUE : 0;
        show("extreme neighbours", () -> {
            TreeMap<Integer, Integer> t = new TreeMap<>(extreme);
            for (int i = 1; i <= 7; i++) {
                t.put(i, i);
            }
            return t.lowerKey(4) + " " + t.floorKey(9) + " " + t.lastKey() + " " + t.descendingMap().firstKey()
                    + " " + t.descendingMap().comparator().compare(1, 2);
        });

        random(0, null);
        random(1, Collections.reverseOrder());
        random(2, extreme);
        for (int order = 0; order < ORDERS.length; order++) {
            for (int kind = 0; kind < KINDS.length; kind++) {
                for (int op = 0; op < OPS.length; op++) {
                    System.out.println(ORDERS[order] + " " + KINDS[kind] + " " + OPS[op] + " " + hash[order][kind][op]);
                }
            }
        }
    }
}
