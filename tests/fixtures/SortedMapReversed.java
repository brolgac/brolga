import java.util.*;
import java.util.function.Supplier;

/**
 * SortedMap.reversed(): the view's order, its writes reaching the map, and the locks a synchronized
 * sorted map's view takes. A sorted map that is not navigable gets SortedMap's own view; a navigable
 * one gets descendingMap(), whichever of the three reversed() descriptors the call names.
 */
public class SortedMapReversed {
    /** A sorted map that is not navigable: only SortedMap's own methods, backed by a TreeMap. */
    static final class Plain extends AbstractMap<String, String> implements SortedMap<String, String> {
        final TreeMap<String, String> t;
        Plain(Comparator<String> c) { t = new TreeMap<>(c); }
        @Override public Set<Map.Entry<String, String>> entrySet() { return t.entrySet(); }
        @Override public String put(String k, String v) { return t.put(k, v); }
        @Override public String get(Object k) { return t.get(k); }
        @Override public String remove(Object k) { return t.remove(k); }
        @Override public boolean containsKey(Object k) { return t.containsKey(k); }
        @Override public Comparator<? super String> comparator() { return t.comparator(); }
        @Override public SortedMap<String, String> subMap(String a, String b) { return t.subMap(a, b); }
        @Override public SortedMap<String, String> headMap(String a) { return t.headMap(a); }
        @Override public SortedMap<String, String> tailMap(String a) { return t.tailMap(a); }
        @Override public String firstKey() { return t.firstKey(); }
        @Override public String lastKey() { return t.lastKey(); }
    }

    /** A sorted map whose reversed() returns its own type. */
    static final class Own extends AbstractMap<String, String> implements SortedMap<String, String> {
        final TreeMap<String, String> t;
        Own(TreeMap<String, String> t) { this.t = t; }
        @Override public Set<Map.Entry<String, String>> entrySet() { return t.entrySet(); }
        @Override public Comparator<? super String> comparator() { return t.comparator(); }
        @Override public SortedMap<String, String> subMap(String a, String b) { return t.subMap(a, b); }
        @Override public SortedMap<String, String> headMap(String a) { return t.headMap(a); }
        @Override public SortedMap<String, String> tailMap(String a) { return t.tailMap(a); }
        @Override public String firstKey() { return t.firstKey(); }
        @Override public String lastKey() { return t.lastKey(); }
        @Override public Own reversed() { return new Own(new TreeMap<>(t.descendingMap())); }
    }

    static Plain plain(Comparator<String> c) {
        Plain m = new Plain(c);
        for (String k : new String[] {"b", "d", "f", "h"}) m.t.put(k, k.toUpperCase());
        return m;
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

    static void order(String name, Comparator<String> c) {
        System.out.println("## order, " + name);
        Plain m = plain(c);
        SortedMap<String, String> r = m.reversed();
        String lo = c == null ? "g" : "c", hi = c == null ? "c" : "g";
        p("view", () -> r);
        p("reversed().reversed() is the map", () -> r.reversed() == m);
        p("keySet", r::keySet);
        p("values", r::values);
        p("entrySet", r::entrySet);
        p("sequencedKeySet().reversed()", () -> r.sequencedKeySet().reversed());
        p("size", r::size);
        p("isEmpty", r::isEmpty);
        p("firstKey", r::firstKey);
        p("lastKey", r::lastKey);
        p("firstEntry", r::firstEntry);
        p("lastEntry", r::lastEntry);
        p("get(d)", () -> r.get("d"));
        p("get(x)", () -> r.get("x"));
        p("containsKey(f)", () -> r.containsKey("f"));
        p("containsValue(F)", () -> r.containsValue("F"));
        p("comparator orders a before b", () -> r.comparator().compare("a", "b"));
        p("headMap(" + lo + ")", () -> r.headMap(lo));
        p("tailMap(" + lo + ")", () -> r.tailMap(lo));
        p("subMap(" + lo + "," + hi + ")", () -> r.subMap(lo, hi));
        p("subMap(" + hi + "," + lo + ")", () -> r.subMap(hi, lo));
        p("headMap(" + lo + ").firstKey", () -> r.headMap(lo).firstKey());
        p("headMap(" + lo + ").lastKey", () -> r.headMap(lo).lastKey());
        p("headMap(" + lo + ").size", () -> r.headMap(lo).size());
        p("tailMap(" + lo + ").reversed()", () -> r.tailMap(lo).reversed());
        p("subMap(" + lo + "," + hi + ").headMap(d)", () -> r.subMap(lo, hi).headMap("d"));
        p("subMap(" + lo + "," + hi + ").headMap(a)", () -> r.subMap(lo, hi).headMap("a"));
        p("subMap(" + lo + "," + hi + ").get(b)", () -> r.subMap(lo, hi).get("b"));
        p("subMap(" + lo + "," + hi + ").containsKey(b)", () -> r.subMap(lo, hi).containsKey("b"));
        p("tailMap(x) is empty", () -> r.tailMap(c == null ? "a" : "x").isEmpty());
        p("tailMap(x).firstKey", () -> r.tailMap(c == null ? "a" : "x").firstKey());
        p("equals the map", () -> r.equals(m));
        p("hashCode equals the map's", () -> r.hashCode() == m.hashCode());
    }

    static void writes(String name, Comparator<String> c) {
        System.out.println("## writes, " + name);
        String lo = c == null ? "g" : "c";
        String inside = c == null ? "e" : "a";
        String outside = c == null ? "a" : "e";
        Plain m = plain(c);
        SortedMap<String, String> r = m.reversed();
        p("put(c)", () -> r.put("c", "C"));
        p("map", () -> m.t);
        p("remove(c)", () -> r.remove("c"));
        p("remove(x)", () -> r.remove("x"));
        p("map", () -> m.t);
        p("headMap(" + lo + ").put(" + inside + ")", () -> r.headMap(lo).put(inside, "IN"));
        p("headMap(" + lo + ").put(" + outside + ")", () -> r.headMap(lo).put(outside, "OUT"));
        p("headMap(" + lo + ").remove(" + outside + ")", () -> r.headMap(lo).remove(outside));
        p("map", () -> m.t);
        p("setValue on first entry", () -> r.entrySet().iterator().next().setValue("Q"));
        p("map", () -> m.t);
        p("iterator remove of first two", () -> {
            Iterator<String> it = r.keySet().iterator();
            it.next();
            it.remove();
            it.next();
            it.remove();
            return m.t;
        });
        p("iterator remove twice", () -> {
            Iterator<String> it = r.keySet().iterator();
            it.next();
            it.remove();
            it.remove();
            return m.t;
        });
        p("pollFirstEntry", r::pollFirstEntry);
        p("pollLastEntry", r::pollLastEntry);
        p("putFirst", () -> r.putFirst("z", "Z"));
        p("putLast", () -> r.putLast("z", "Z"));
        p("putAll", () -> { r.putAll(Map.of("p", "P", "q", "Q")); return m.t; });
        p("view", () -> r);
        p("headMap(" + lo + ").clear()", () -> { r.headMap(lo).clear(); return m.t; });
        p("clear()", () -> { r.clear(); return m.t; });
        p("firstKey of empty", r::firstKey);
        p("lastKey of empty", r::lastKey);
        p("firstEntry of empty", r::firstEntry);
        SortedMap<String, String> u = Collections.unmodifiableSortedMap(plain(c));
        p("unmodifiable view", u::reversed);
        p("unmodifiable view reversed() is the map", () -> u.reversed().reversed() == u);
        p("unmodifiable view put", () -> u.reversed().put("c", "C"));
    }

    static Object lock;
    static final TreeSet<String> held = new TreeSet<>();

    /** A key that records whether the synchronized map's lock is held whenever it is compared. */
    static final class Rec implements Comparable<Rec> {
        final String n;
        Rec(String n) { this.n = n; }
        @Override public int compareTo(Rec o) {
            if (lock != null) held.add(Thread.holdsLock(lock) ? "held" : "free");
            return n.compareTo(o.n);
        }
        @Override public String toString() { return n; }
    }

    static void locked(String label, Supplier<Object> f) {
        held.clear();
        String r;
        try {
            r = String.valueOf(f.get());
        } catch (RuntimeException e) {
            r = e.getClass().getSimpleName();
        }
        System.out.println(label + " -> " + r + " | compared with the lock " + held);
    }

    static void synchronizedView() {
        System.out.println("## synchronizedSortedMap(m).reversed()");
        TreeMap<Rec, String> t = new TreeMap<>();
        for (String k : new String[] {"b", "d", "f"}) t.put(new Rec(k), k.toUpperCase());
        SortedMap<Rec, String> s = Collections.synchronizedSortedMap(t);
        lock = s;
        SortedMap<Rec, String> r = s.reversed();
        locked("reversed().reversed() is the wrapper", () -> r.reversed() == s);
        locked("view", () -> r);
        locked("get(d)", () -> r.get(new Rec("d")));
        locked("containsKey(b)", () -> r.containsKey(new Rec("b")));
        locked("put(c)", () -> r.put(new Rec("c"), "C"));
        locked("remove(c)", () -> r.remove(new Rec("c")));
        locked("firstKey", r::firstKey);
        locked("lastKey", r::lastKey);
        locked("headMap(c)", () -> r.headMap(new Rec("c")));
        locked("headMap(c).put(e)", () -> r.headMap(new Rec("c")).put(new Rec("e"), "E"));
        locked("keySet", r::keySet);
        locked("pollFirstEntry", r::pollFirstEntry);
        locked("map", () -> t);
        SortedMap<Rec, String> sub = s.subMap(new Rec("a"), new Rec("z"));
        locked("subMap view", sub::reversed);
        locked("subMap view get(b)", () -> sub.reversed().get(new Rec("b")));
        locked("subMap view firstKey", () -> sub.reversed().firstKey());
        lock = null;
    }

    static void descriptors() {
        System.out.println("## descriptors");
        TreeMap<String, String> t = new TreeMap<>(Map.of("a", "A", "b", "B", "c", "C"));
        NavigableMap<String, String> nav = t;
        SortedMap<String, String> sorted = t;
        SequencedMap<String, String> seq = t;
        p("NavigableMap.reversed()", nav::reversed);
        p("SortedMap.reversed()", sorted::reversed);
        p("SequencedMap.reversed()", seq::reversed);
        p("SortedMap.reversed() writes", () -> { sorted.reversed().put("d", "D"); return t; });
        p("NavigableMap view is navigable", () -> sorted.reversed() instanceof NavigableMap);
        Plain plain = plain(null);
        SequencedMap<String, String> plainSeq = plain;
        p("plain as SequencedMap", plainSeq::reversed);
        p("plain as SequencedMap reversed twice", () -> plainSeq.reversed().reversed() == plain);
        Own own = new Own(new TreeMap<>(Map.of("a", "A", "b", "B")));
        SortedMap<String, String> ownSorted = own;
        SequencedMap<String, String> ownSeq = own;
        p("own reversed() as Own", () -> own.reversed().getClass().getSimpleName() + own.reversed());
        p("own reversed() as SortedMap", () -> ownSorted.reversed().getClass().getSimpleName() + ownSorted.reversed());
        p("own reversed() as SequencedMap", () -> ownSeq.reversed().getClass().getSimpleName() + ownSeq.reversed());
        SortedMap<String, String> head = t.headMap("c");
        p("TreeMap headMap reversed()", head::reversed);
        SortedMap<String, String> syncNav = Collections.synchronizedNavigableMap(t);
        p("synchronizedNavigableMap as SortedMap", syncNav::reversed);
    }

    /** Map's default methods on the view and on a range of it, for present, null-mapped and absent keys. */
    static void defaults() {
        String[] keys = {"b", "d", "x", "f"};
        for (boolean ranged : new boolean[] {false, true}) {
            System.out.println("## Map defaults, " + (ranged ? "reversed().headMap(c)" : "reversed()"));
            for (String k : keys) {
                dflt("getOrDefault(" + k + ")", ranged, r -> r.getOrDefault(k, "Z"));
                dflt("replace(" + k + ",V)", ranged, r -> r.replace(k, "V"));
                dflt("replace(" + k + ",old,V)", ranged, r -> r.replace(k, k.toUpperCase(), "V"));
                dflt("replace(" + k + ",null,V)", ranged, r -> r.replace(k, null, "V"));
                dflt("remove(" + k + ",old)", ranged, r -> r.remove(k, k.toUpperCase()));
                dflt("remove(" + k + ",null)", ranged, r -> r.remove(k, null));
                dflt("compute(" + k + ")", ranged, r -> r.compute(k, (q, v) -> q + v));
                dflt("compute(" + k + ") to null", ranged, r -> r.compute(k, (q, v) -> null));
                dflt("computeIfAbsent(" + k + ")", ranged, r -> r.computeIfAbsent(k, q -> "N"));
                dflt("computeIfPresent(" + k + ") to null", ranged, r -> r.computeIfPresent(k, (q, v) -> null));
                dflt("merge(" + k + ")", ranged, r -> r.merge(k, "M", String::concat));
                dflt("putIfAbsent(" + k + ")", ranged, r -> r.putIfAbsent(k, "P"));
            }
            dflt("forEach", ranged, r -> {
                StringBuilder b = new StringBuilder();
                r.forEach((q, v) -> b.append(q).append('=').append(v).append(' '));
                return b;
            });
            dflt("replaceAll", ranged, r -> { r.replaceAll((q, v) -> q + v); return r; });
        }
    }

    static void dflt(String label, boolean ranged, java.util.function.Function<SortedMap<String, String>, Object> f) {
        Plain m = new Plain(null);
        m.t.put("b", "B");
        m.t.put("d", null);
        m.t.put("f", "F");
        SortedMap<String, String> r = ranged ? m.reversed().headMap("c") : m.reversed();
        p(label, () -> f.apply(r) + " | map " + m.t);
    }

    public static void main(String[] args) {
        order("natural", null);
        order("comparator", Comparator.reverseOrder());
        writes("natural", null);
        writes("comparator", Comparator.reverseOrder());
        synchronizedView();
        descriptors();
        defaults();
    }
}
