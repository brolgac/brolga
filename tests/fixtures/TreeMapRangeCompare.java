import java.util.*;
import java.util.function.*;

/**
 * Which key each range check of a TreeMap or TreeSet view asks, and with which argument: every view
 * operation runs with a key class that prints each compareTo receiver and argument, and again with a
 * comparator that prints its two arguments. Only comparisons between two different keys that the map
 * does not hold are printed: those are the checks against a view's bounds. A comparison with a stored
 * key depends on the shape of the tree, and a key compared with itself is a type check.
 */
public class TreeMapRangeCompare {
    static boolean logging;
    static final StringBuilder trace = new StringBuilder();

    static void note(String s) {
        if (logging) {
            if (trace.length() > 0) trace.append(' ');
            trace.append(s);
        }
    }

    /** A key: stored in the map, a view's bound (upper case), or an argument (lower case). */
    static final class K implements Comparable<K> {
        final String name;
        final boolean stored;
        K(String name, boolean stored) { this.name = name; this.stored = stored; }
        @Override public int compareTo(K o) {
            if (!stored && !o.stored && this != o) note(this + "." + o);
            return name.toLowerCase().compareTo(o.name.toLowerCase());
        }
        @Override public String toString() { return name; }
    }

    static final Comparator<K> PRINTING = (a, b) -> {
        if (!a.stored && !b.stored && a != b) note(a + "~" + b);
        return a.name.toLowerCase().compareTo(b.name.toLowerCase());
    };

    static Comparator<K> order;

    static NavigableMap<K, String> nav(SortedMap<K, String> m) { return (NavigableMap<K, String>) m; }

    static K k(String s) { return new K(s, false); }

    static K bound(String s) { return new K(s.toUpperCase(), false); }

    static TreeMap<K, String> map() {
        TreeMap<K, String> m = order == null ? new TreeMap<>() : new TreeMap<>(order);
        for (String s : new String[] {"b", "d", "f", "h", "j"}) m.put(new K(s, true), s.toUpperCase());
        return m;
    }

    static TreeSet<K> set() {
        TreeSet<K> t = order == null ? new TreeSet<>() : new TreeSet<>(order);
        for (String s : new String[] {"b", "d", "f", "h", "j"}) t.add(new K(s, true));
        return t;
    }

    static String show(Object o) {
        if (o instanceof Map.Entry<?, ?> e) return e.getKey() + "=" + e.getValue();
        if (o instanceof Iterator<?> it) {
            StringBuilder s = new StringBuilder("[");
            while (it.hasNext()) s.append(show(it.next())).append(it.hasNext() ? "," : "");
            return s.append("]").toString();
        }
        if (o instanceof Collection<?> c) return show(c.iterator());
        if (o instanceof Map<?, ?> m) return show(m.entrySet().iterator());
        return String.valueOf(o);
    }

    /** Builds the subject with logging off, then runs the operation with logging on. */
    static <T> void op(String label, Supplier<T> make, Function<T, Object> f) {
        T subject = make.get();
        trace.setLength(0);
        logging = true;
        String result;
        try {
            result = show(f.apply(subject));
        } catch (RuntimeException e) {
            result = e.getClass().getSimpleName();
        }
        logging = false;
        System.out.println(label + " -> " + result + " | " + trace);
    }

    static final String[] PROBES = {"a", "b", "c", "d", "g", "h", "i", "j", "k"};

    static void mapOps(String name, Supplier<NavigableMap<K, String>> view) {
        System.out.println("## " + name);
        op("make", () -> null, x -> view.get());
        op("toString", view, x -> show(x));
        op("size", view, NavigableMap::size);
        op("isEmpty", view, NavigableMap::isEmpty);
        op("firstKey", view, NavigableMap::firstKey);
        op("lastKey", view, NavigableMap::lastKey);
        op("firstEntry", view, NavigableMap::firstEntry);
        op("lastEntry", view, NavigableMap::lastEntry);
        op("pollFirstEntry", view, NavigableMap::pollFirstEntry);
        op("pollLastEntry", view, NavigableMap::pollLastEntry);
        op("descendingKeys", view, x -> x.descendingKeySet().iterator());
        op("values", view, x -> x.values());
        op("clear", view, x -> { x.clear(); return x.size(); });
        op("iteratorRemove", view, x -> {
            Iterator<K> it = x.keySet().iterator();
            it.next();
            it.remove();
            return it;
        });
        for (String p : PROBES) {
            op("get(" + p + ")", view, x -> x.get(k(p)));
            op("containsKey(" + p + ")", view, x -> x.containsKey(k(p)));
            op("put(" + p + ")", view, x -> x.put(k(p), "N"));
            op("remove(" + p + ")", view, x -> x.remove(k(p)));
            op("putIfAbsent(" + p + ")", view, x -> x.putIfAbsent(k(p), "N"));
            op("merge(" + p + ")", view, x -> x.merge(k(p), "N", String::concat));
            op("mergeToNull(" + p + ")", view, x -> x.merge(k(p), "N", (a, b) -> { note("fn"); return null; }));
            op("computeIfAbsent(" + p + ")", view, x -> x.computeIfAbsent(k(p), q -> { note("fn"); return "N"; }));
            op("computeIfAbsentNull(" + p + ")", view, x -> x.computeIfAbsent(k(p), q -> { note("fn"); return null; }));
            op("computeIfPresent(" + p + ")", view, x -> x.computeIfPresent(k(p), (q, v) -> { note("fn"); return "N"; }));
            op("computeIfPresentNull(" + p + ")", view, x -> x.computeIfPresent(k(p), (q, v) -> { note("fn"); return null; }));
            op("compute(" + p + ")", view, x -> x.compute(k(p), (q, v) -> { note("fn"); return "N"; }));
            op("computeNull(" + p + ")", view, x -> x.compute(k(p), (q, v) -> { note("fn"); return null; }));
            op("replace(" + p + ")", view, x -> x.replace(k(p), "N"));
            op("replace3(" + p + ")", view, x -> x.replace(k(p), p.toUpperCase(), "N"));
            op("remove2(" + p + ")", view, x -> x.remove(k(p), p.toUpperCase()));
            op("getOrDefault(" + p + ")", view, x -> x.getOrDefault(k(p), "N"));
            op("ceilingKey(" + p + ")", view, x -> x.ceilingKey(k(p)));
            op("floorKey(" + p + ")", view, x -> x.floorKey(k(p)));
            op("higherKey(" + p + ")", view, x -> x.higherKey(k(p)));
            op("lowerKey(" + p + ")", view, x -> x.lowerKey(k(p)));
            op("ceilingEntry(" + p + ")", view, x -> x.ceilingEntry(k(p)));
            op("lowerEntry(" + p + ")", view, x -> x.lowerEntry(k(p)));
            op("entryContains(" + p + ")", view, x -> x.entrySet().contains(Map.entry(k(p), p.toUpperCase())));
            op("entryRemove(" + p + ")", view, x -> x.entrySet().remove(Map.entry(k(p), p.toUpperCase())));
            op("headMap(" + p + ")", view, x -> x.headMap(k(p)));
            op("headMap(" + p + ",true)", view, x -> x.headMap(k(p), true));
            op("tailMap(" + p + ")", view, x -> x.tailMap(k(p)));
            op("tailMap(" + p + ",false)", view, x -> x.tailMap(k(p), false));
            op("keyContains(" + p + ")", view, x -> x.navigableKeySet().contains(k(p)));
            op("keyRemove(" + p + ")", view, x -> x.navigableKeySet().remove(k(p)));
            op("keyCeiling(" + p + ")", view, x -> x.navigableKeySet().ceiling(k(p)));
            op("keyHeadSet(" + p + ")", view, x -> x.navigableKeySet().headSet(k(p), true));
            op("descKeyTailSet(" + p + ")", view, x -> x.descendingKeySet().tailSet(k(p)));
            op("descGet(" + p + ")", view, x -> x.descendingMap().get(k(p)));
            op("descHeadMap(" + p + ")", view, x -> x.descendingMap().headMap(k(p), false));
            op("descTailMap(" + p + ",true)", view, x -> x.descendingMap().tailMap(k(p), true));
            op("descFloorKey(" + p + ")", view, x -> x.descendingMap().floorKey(k(p)));
            op("descHigherKey(" + p + ")", view, x -> x.descendingMap().higherKey(k(p)));
        }
        String[][] pairs = {{"a", "k"}, {"c", "i"}, {"d", "h"}, {"b", "j"}, {"e", "e"}, {"h", "d"}};
        for (String[] q : pairs) {
            String lo = q[0], hi = q[1];
            op("subMap(" + lo + "," + hi + ")", view, x -> x.subMap(k(lo), k(hi)));
            op("subMap(" + lo + ",false," + hi + ",true)", view, x -> x.subMap(k(lo), false, k(hi), true));
            op("descSubMap(" + hi + "," + lo + ")", view, x -> x.descendingMap().subMap(k(hi), true, k(lo), false));
            op("keySubSet(" + lo + "," + hi + ")", view, x -> x.navigableKeySet().subSet(k(lo), k(hi)));
        }
    }

    static void setOps(String name, Supplier<NavigableSet<K>> view) {
        System.out.println("## " + name);
        op("make", () -> null, x -> view.get());
        op("first", view, NavigableSet::first);
        op("last", view, NavigableSet::last);
        op("pollFirst", view, NavigableSet::pollFirst);
        op("descendingIterator", view, NavigableSet::descendingIterator);
        for (String p : PROBES) {
            op("contains(" + p + ")", view, x -> x.contains(k(p)));
            op("add(" + p + ")", view, x -> x.add(k(p)));
            op("remove(" + p + ")", view, x -> x.remove(k(p)));
            op("floor(" + p + ")", view, x -> x.floor(k(p)));
            op("higher(" + p + ")", view, x -> x.higher(k(p)));
            op("headSet(" + p + ")", view, x -> x.headSet(k(p)));
            op("tailSet(" + p + ",false)", view, x -> x.tailSet(k(p), false));
            op("descContains(" + p + ")", view, x -> x.descendingSet().contains(k(p)));
            op("descHeadSet(" + p + ")", view, x -> x.descendingSet().headSet(k(p), true));
        }
        op("subSet(c,i)", view, x -> x.subSet(k("c"), k("i")));
        op("subSet(a,true,k,true)", view, x -> x.subSet(k("a"), true, k("k"), true));
    }

    static void all(String label) {
        System.out.println("# " + label);
        mapOps("subMap(c,i)", () -> nav(map().subMap(bound("c"), bound("i"))));
        mapOps("subMap(d,true,h,true)", () -> map().subMap(bound("d"), true, bound("h"), true));
        mapOps("headMap(g)", () -> nav(map().headMap(bound("g"))));
        mapOps("headMap(h,true)", () -> map().headMap(bound("h"), true));
        mapOps("tailMap(c)", () -> nav(map().tailMap(bound("c"))));
        mapOps("tailMap(d,false)", () -> map().tailMap(bound("d"), false));
        mapOps("descendingMap.subMap(i,c)", () -> nav(map().descendingMap().subMap(bound("i"), bound("c"))));
        mapOps("headMap(i).tailMap(c)", () -> nav(nav(map().headMap(bound("i"))).tailMap(bound("c"))));
        mapOps("subMap(b,j).descendingMap", () -> map().subMap(bound("b"), true, bound("j"), true).descendingMap());
        setOps("TreeSet.subSet(c,i)", () -> set().subSet(bound("c"), true, bound("i"), false));
        setOps("TreeSet.headSet(g)", () -> set().headSet(bound("g"), false));
        setOps("TreeSet.tailSet(d,true).descendingSet", () -> set().tailSet(bound("d"), true).descendingSet());
        setOps("TreeMap.navigableKeySet.subSet(c,i)", () -> map().navigableKeySet().subSet(bound("c"), true, bound("i"), false));
    }

    public static void main(String[] args) {
        order = null;
        all("natural ordering");
        order = PRINTING;
        all("comparator");
    }
}
