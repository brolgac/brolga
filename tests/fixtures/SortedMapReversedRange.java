import java.util.*;
import java.util.function.Supplier;

/**
 * SortedMap.reversed() where ranges meet: the view of a map that is itself a range, the bounds a range
 * of the view accepts, and an iterator of the view while the map changes. The map is not navigable and
 * neither are its ranges, so every view here is SortedMap's own.
 */
public class SortedMapReversedRange {
    /** A sorted map that is not navigable, and whose ranges are not navigable either. */
    static final class Plain extends AbstractMap<Integer, String> implements SortedMap<Integer, String> {
        final SortedMap<Integer, String> t;
        Plain(SortedMap<Integer, String> t) { this.t = t; }
        @Override public Set<Map.Entry<Integer, String>> entrySet() { return t.entrySet(); }
        @Override public String put(Integer k, String v) { return t.put(k, v); }
        @Override public String get(Object k) { return t.get(k); }
        @Override public String remove(Object k) { return t.remove(k); }
        @Override public boolean containsKey(Object k) { return t.containsKey(k); }
        @Override public Comparator<? super Integer> comparator() { return t.comparator(); }
        @Override public SortedMap<Integer, String> subMap(Integer a, Integer b) { return new Plain(t.subMap(a, b)); }
        @Override public SortedMap<Integer, String> headMap(Integer a) { return new Plain(t.headMap(a)); }
        @Override public SortedMap<Integer, String> tailMap(Integer a) { return new Plain(t.tailMap(a)); }
        @Override public Integer firstKey() { return t.firstKey(); }
        @Override public Integer lastKey() { return t.lastKey(); }
    }

    static final int[] KEYS = {5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55};

    /** The keys 10 to 50 in steps of 10. With a comparator the map's order is descending. */
    static Plain plain(boolean descending) {
        TreeMap<Integer, String> t = new TreeMap<>(descending ? Comparator.reverseOrder() : null);
        for (int k = 10; k <= 50; k += 10) t.put(k, "v" + k);
        return new Plain(t);
    }

    /** The map's keys from 20 to 40, with the bound that comes last in its order excluded. */
    static SortedMap<Integer, String> range(Plain m, boolean descending) {
        return descending ? m.subMap(40, 20) : m.subMap(20, 40);
    }

    static void p(String label, Supplier<Object> f) {
        String r;
        try {
            r = String.valueOf(f.get());
        } catch (RuntimeException e) {
            r = e.getClass().getSimpleName();
        }
        System.out.println(label + " -> " + r);
    }

    /** The view of a map that is a range: bounds outside the map's own range are answered, not thrown. */
    static void viewOfRange(boolean descending) {
        System.out.println("## view of a range, " + (descending ? "comparator" : "natural"));
        Plain m = plain(descending);
        SortedMap<Integer, String> r = range(m, descending).reversed();
        p("range", () -> range(m, descending));
        p("view", () -> r);
        for (int k : KEYS) {
            p("tailMap(" + k + ")", () -> r.tailMap(k));
            p("tailMap(" + k + ").firstKey", () -> r.tailMap(k).firstKey());
            p("tailMap(" + k + ").lastKey", () -> r.tailMap(k).lastKey());
            p("tailMap(" + k + ").size", () -> r.tailMap(k).size());
            p("tailMap(" + k + ").isEmpty", () -> r.tailMap(k).isEmpty());
            p("headMap(" + k + ")", () -> r.headMap(k));
            p("headMap(" + k + ").firstKey", () -> r.headMap(k).firstKey());
            p("headMap(" + k + ").lastKey", () -> r.headMap(k).lastKey());
            p("put(" + k + ")", () -> {
                Plain q = plain(descending);
                return range(q, descending).reversed().put(k, "x") + " " + q.t;
            });
            p("tailMap(" + (descending ? 15 : 45) + ").put(" + k + ")", () -> {
                Plain q = plain(descending);
                return range(q, descending).reversed().tailMap(descending ? 15 : 45).put(k, "x") + " " + q.t;
            });
        }
        p("subMap(45,15)", () -> r.subMap(45, 15));
        p("subMap(15,45)", () -> r.subMap(15, 45));
        p("subMap(45,25)", () -> r.subMap(45, 25));
        p("subMap(25,45)", () -> r.subMap(25, 45));
        p("subMap(35,5)", () -> r.subMap(35, 5));
        p("subMap(5,35)", () -> r.subMap(5, 35));
        p("view of an empty range", () -> (descending ? m.subMap(25, 22) : m.subMap(22, 25)).reversed());
        p("view of an empty range, tailMap(45)", () -> (descending ? m.subMap(25, 22) : m.subMap(22, 25)).reversed().tailMap(45));
        p("view of an empty range, tailMap(5).firstKey",
                () -> (descending ? m.subMap(25, 22) : m.subMap(22, 25)).reversed().tailMap(5).firstKey());
    }

    /** A range of the view: a bound of a range made from it lies inside it, so its excluded bound is refused. */
    static void boundsOfRange(boolean descending) {
        System.out.println("## bounds of a range of the view, " + (descending ? "comparator" : "natural"));
        Plain m = plain(descending);
        SortedMap<Integer, String> v = descending ? m.reversed().subMap(10, 40) : m.reversed().subMap(40, 10);
        p("view", () -> v);
        for (int k : KEYS) {
            p("headMap(" + k + ")", () -> v.headMap(k));
            p("tailMap(" + k + ")", () -> v.tailMap(k));
        }
        int[][] subs = {{30, 10}, {40, 10}, {40, 20}, {40, 40}, {10, 10}, {20, 20}, {30, 15}, {45, 20}, {30, 5},
                {10, 40}, {10, 30}, {20, 30}, {30, 20}, {15, 15}, {5, 5}, {45, 45}};
        for (int[] s : subs) p("subMap(" + s[0] + "," + s[1] + ")", () -> v.subMap(s[0], s[1]));
        int in = descending ? 30 : 20, out = descending ? 20 : 30;
        p("headMap(" + in + ").headMap(" + in + ")", () -> v.headMap(in).headMap(in));
        p("headMap(" + in + ").tailMap(" + in + ")", () -> v.headMap(in).tailMap(in));
        p("headMap(" + in + ").subMap(" + out + "," + in + ")", () -> v.headMap(in).subMap(out, in));
        p("headMap(" + in + ").subMap(" + in + "," + out + ")", () -> v.headMap(in).subMap(in, out));
        p("headMap(" + in + ").subMap(" + in + "," + in + ")", () -> v.headMap(in).subMap(in, in));
        p("tailMap(" + out + ").tailMap(" + out + ")", () -> v.tailMap(out).tailMap(out));
        p("tailMap(" + out + ").headMap(" + out + ")", () -> v.tailMap(out).headMap(out));
        p("get(10)", () -> v.get(10));
        p("get(40)", () -> v.get(40));
        p("containsKey(10)", () -> v.containsKey(10));
        p("containsKey(40)", () -> v.containsKey(40));
        p("put(10)", () -> v.put(10, "x"));
        p("put(40)", () -> v.put(40, "x"));
        p("remove(10)", () -> v.remove(10));
        p("remove(40)", () -> v.remove(40));
        p("map", () -> m.t);
        SortedMap<Integer, String> whole = m.reversed();
        p("whole view headMap(60)", () -> whole.headMap(60));
        p("whole view headMap(0)", () -> whole.headMap(0));
        p("whole view tailMap(60)", () -> whole.tailMap(60));
        p("whole view tailMap(0)", () -> whole.tailMap(0));
        p("whole view subMap(10,40)", () -> whole.subMap(10, 40));
        p("whole view subMap(40,10)", () -> whole.subMap(40, 10));
    }

    /** Walks the view's keys, and puts a key into the map when the walk reaches another. */
    static String walk(SortedMap<Integer, String> v, Plain m, int at, int add) {
        StringBuilder b = new StringBuilder();
        for (Integer k : v.keySet()) {
            b.append(k).append(' ');
            if (k == at) m.put(add, "v" + add);
        }
        return b.toString().trim();
    }

    /** An iterator reads the map as it is at each step: a key put ahead of it is visited. */
    static void iteratorSeesChanges(boolean descending) {
        System.out.println("## iterator while the map changes, " + (descending ? "comparator" : "natural"));
        int[][] adds = {{40, 35}, {40, 45}, {30, 25}, {30, 35}, {20, 15}, {20, 5}, {10, 5}, {50, 45}, {50, 55}};
        for (int[] s : adds) {
            String what = "at " + s[0] + " put " + s[1];
            p("view of 20 30 40, " + what, () -> {
                Plain q = plain(descending);
                q.remove(50);
                q.remove(10);
                return walk(q.reversed(), q, s[0], s[1]);
            });
            p("range of the view, " + what, () -> {
                Plain q = plain(descending);
                return walk(descending ? q.reversed().subMap(15, 45) : q.reversed().subMap(45, 15), q, s[0], s[1]);
            });
            p("view of a range, " + what, () -> {
                Plain q = plain(descending);
                return walk((descending ? q.subMap(45, 15) : q.subMap(15, 45)).reversed(), q, s[0], s[1]);
            });
        }
        p("a key removed ahead", () -> {
            Plain q = plain(descending);
            StringBuilder b = new StringBuilder();
            for (Integer k : q.reversed().keySet()) {
                b.append(k).append(' ');
                if (k == 40) q.remove(descending ? 50 : 30);
            }
            return b.toString().trim();
        });
        p("a key put after the walk ended", () -> {
            Plain q = plain(descending);
            Iterator<Integer> it = q.reversed().keySet().iterator();
            StringBuilder b = new StringBuilder();
            while (it.hasNext()) b.append(it.next()).append(' ');
            b.append(it.hasNext()).append(' ');
            q.put(descending ? 55 : 5, "n");
            return b.append(it.hasNext()).append(' ').append(it.next()).append(' ').append(it.hasNext());
        });
        p("a key put between hasNext and next", () -> {
            Plain q = plain(descending);
            Iterator<Integer> it = q.reversed().keySet().iterator();
            StringBuilder b = new StringBuilder();
            b.append(it.next()).append(' ').append(it.hasNext());
            q.put(descending ? 15 : 45, "n");
            while (it.hasNext()) b.append(' ').append(it.next());
            return b;
        });
        p("remove through the iterator, then on", () -> {
            Plain q = plain(descending);
            Iterator<Integer> it = q.reversed().keySet().iterator();
            StringBuilder b = new StringBuilder();
            b.append(it.next());
            it.next();
            it.remove();
            while (it.hasNext()) b.append(' ').append(it.next());
            return b + " " + q.t;
        });
        p("remove before next", () -> {
            plain(descending).reversed().keySet().iterator().remove();
            return "removed";
        });
        p("next of an empty view", () -> new Plain(new TreeMap<>()).reversed().keySet().iterator().next());
        p("next past the end", () -> {
            Iterator<Integer> it = plain(descending).reversed().tailMap(descending ? 45 : 15).keySet().iterator();
            return it.next() + " " + it.hasNext() + " " + it.next();
        });
    }

    public static void main(String[] args) {
        for (boolean descending : new boolean[] {false, true}) {
            viewOfRange(descending);
            boundsOfRange(descending);
            iteratorSeesChanges(descending);
        }
    }
}
