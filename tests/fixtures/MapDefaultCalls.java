import java.util.*;
import java.util.concurrent.ConcurrentMap;
import java.util.function.*;

/**
 * Which calls each default method of Map, ConcurrentMap and NavigableMap makes on the map, in order: a
 * map that implements only what it must, and logs get, containsKey, put, remove and its entries, runs
 * each default for a present key, an absent key and a key mapped to null. A ConcurrentMap also logs
 * its own putIfAbsent, remove and replace.
 */
public class MapDefaultCalls {
    static final StringBuilder log = new StringBuilder();

    static void note(String s) {
        if (log.length() > 0) log.append(' ');
        log.append(s);
    }

    /** An entry that logs reads and writes of the backing map's entry. */
    static final class LogEntry implements Map.Entry<String, String> {
        final Map.Entry<String, String> e;
        LogEntry(Map.Entry<String, String> e) { this.e = e; }
        @Override public String getKey() { note("getKey:" + e.getKey()); return e.getKey(); }
        @Override public String getValue() { note("getValue:" + e.getKey()); return e.getValue(); }
        @Override public String setValue(String v) { note("setValue:" + e.getKey() + "=" + v); return e.setValue(v); }
    }

    static Set<Map.Entry<String, String>> entries(Map<String, String> backing) {
        return new AbstractSet<>() {
            @Override public Iterator<Map.Entry<String, String>> iterator() {
                note("iterator");
                Iterator<Map.Entry<String, String>> it = backing.entrySet().iterator();
                return new Iterator<>() {
                    @Override public boolean hasNext() { return it.hasNext(); }
                    @Override public Map.Entry<String, String> next() { return new LogEntry(it.next()); }
                    @Override public void remove() { note("iterator.remove"); it.remove(); }
                };
            }
            @Override public int size() { return backing.size(); }
        };
    }

    static final class LogMap extends AbstractMap<String, String> {
        final Map<String, String> backing = new LinkedHashMap<>();
        @Override public Set<Map.Entry<String, String>> entrySet() { note("entrySet"); return entries(backing); }
        @Override public String get(Object k) { note("get:" + k); return backing.get(k); }
        @Override public boolean containsKey(Object k) { note("containsKey:" + k); return backing.containsKey(k); }
        @Override public String put(String k, String v) { note("put:" + k + "=" + v); return backing.put(k, v); }
        @Override public String remove(Object k) { note("remove:" + k); return backing.remove(k); }
    }

    static final class LogConcurrentMap extends AbstractMap<String, String> implements ConcurrentMap<String, String> {
        final Map<String, String> backing = new LinkedHashMap<>();
        @Override public Set<Map.Entry<String, String>> entrySet() { note("entrySet"); return entries(backing); }
        @Override public String get(Object k) { note("get:" + k); return backing.get(k); }
        @Override public boolean containsKey(Object k) { note("containsKey:" + k); return backing.containsKey(k); }
        @Override public String put(String k, String v) { note("put:" + k + "=" + v); return backing.put(k, v); }
        @Override public String remove(Object k) { note("remove:" + k); return backing.remove(k); }
        @Override public String putIfAbsent(String k, String v) { note("putIfAbsent:" + k + "=" + v); return backing.putIfAbsent(k, v); }
        @Override public boolean remove(Object k, Object v) { note("remove:" + k + "=" + v); return backing.remove(k, v); }
        @Override public boolean replace(String k, String o, String n) { note("replace:" + k + "=" + o + ">" + n); return backing.replace(k, o, n); }
        @Override public String replace(String k, String v) { note("replace:" + k + "=" + v); return backing.replace(k, v); }
    }

    static <M extends Map<String, String>> void fill(M m) {
        Map<String, String> b = m instanceof LogMap l ? l.backing : ((LogConcurrentMap) m).backing;
        b.put("p", "P");
        b.put("n", null);
        b.put("q", "Q");
    }

    static void op(Supplier<Map<String, String>> make, String label, Function<Map<String, String>, Object> f) {
        Map<String, String> m = make.get();
        log.setLength(0);
        String result;
        try {
            result = String.valueOf(f.apply(m));
        } catch (RuntimeException e) {
            result = e.getClass().getSimpleName();
        }
        String calls = log.toString();
        log.setLength(0);
        Map<String, String> b = m instanceof LogMap l ? l.backing : ((LogConcurrentMap) m).backing;
        System.out.println(label + " -> " + result + " | " + calls + " | " + b);
    }

    static void run(String name, Supplier<Map<String, String>> make) {
        System.out.println("## " + name);
        BiFunction<String, String, String> concat = (k, v) -> { note("fn:" + k + "," + v); return k + v; };
        BiFunction<String, String, String> toNull = (k, v) -> { note("fn:" + k + "," + v); return null; };
        for (String k : new String[] {"p", "a", "n"}) {
            op(make, "getOrDefault(" + k + ")", m -> m.getOrDefault(k, "D"));
            op(make, "putIfAbsent(" + k + ")", m -> m.putIfAbsent(k, "V"));
            op(make, "remove(" + k + ",P)", m -> m.remove(k, "P"));
            op(make, "remove(" + k + ",null)", m -> m.remove(k, null));
            op(make, "replace(" + k + ",P,V)", m -> m.replace(k, "P", "V"));
            op(make, "replace(" + k + ",null,V)", m -> m.replace(k, null, "V"));
            op(make, "replace(" + k + ",V)", m -> m.replace(k, "V"));
            op(make, "computeIfAbsent(" + k + ")", m -> m.computeIfAbsent(k, x -> { note("fn:" + x); return "V"; }));
            op(make, "computeIfAbsentNull(" + k + ")", m -> m.computeIfAbsent(k, x -> { note("fn:" + x); return null; }));
            op(make, "computeIfPresent(" + k + ")", m -> m.computeIfPresent(k, concat));
            op(make, "computeIfPresentNull(" + k + ")", m -> m.computeIfPresent(k, toNull));
            op(make, "compute(" + k + ")", m -> m.compute(k, concat));
            op(make, "computeNull(" + k + ")", m -> m.compute(k, toNull));
            op(make, "merge(" + k + ")", m -> m.merge(k, "V", concat));
            op(make, "mergeNull(" + k + ")", m -> m.merge(k, "V", toNull));
        }
        op(make, "forEach", m -> { m.forEach((k, v) -> note("fn:" + k + "," + v)); return null; });
        op(make, "replaceAll", m -> { m.replaceAll(concat); return null; });
        op(make, "replaceAllNull", m -> { m.replaceAll(toNull); return null; });
        op(make, "putIfAbsentNullValue", m -> m.putIfAbsent("a", null));
        op(make, "computeIfAbsentNullFn", m -> m.computeIfAbsent("a", null));
        op(make, "mergeNullValue", m -> m.merge("p", null, concat));
        op(make, "mergeNullFn", m -> m.merge("p", "V", null));
        op(make, "forEachNull", m -> { m.forEach(null); return null; });
    }

    /** A navigable map that implements only what it must, by asking a TreeMap, and logs descendingMap. */
    static final class LogNavigableMap extends AbstractMap<String, String> implements NavigableMap<String, String> {
        final TreeMap<String, String> backing = new TreeMap<>(Map.of("p", "P", "q", "Q"));
        @Override public Set<Map.Entry<String, String>> entrySet() { return backing.entrySet(); }
        @Override public Comparator<? super String> comparator() { return backing.comparator(); }
        @Override public String firstKey() { return backing.firstKey(); }
        @Override public String lastKey() { return backing.lastKey(); }
        @Override public Map.Entry<String, String> lowerEntry(String k) { return backing.lowerEntry(k); }
        @Override public String lowerKey(String k) { return backing.lowerKey(k); }
        @Override public Map.Entry<String, String> floorEntry(String k) { return backing.floorEntry(k); }
        @Override public String floorKey(String k) { return backing.floorKey(k); }
        @Override public Map.Entry<String, String> ceilingEntry(String k) { return backing.ceilingEntry(k); }
        @Override public String ceilingKey(String k) { return backing.ceilingKey(k); }
        @Override public Map.Entry<String, String> higherEntry(String k) { return backing.higherEntry(k); }
        @Override public String higherKey(String k) { return backing.higherKey(k); }
        @Override public Map.Entry<String, String> firstEntry() { return backing.firstEntry(); }
        @Override public Map.Entry<String, String> lastEntry() { return backing.lastEntry(); }
        @Override public Map.Entry<String, String> pollFirstEntry() { return backing.pollFirstEntry(); }
        @Override public Map.Entry<String, String> pollLastEntry() { return backing.pollLastEntry(); }
        @Override public NavigableMap<String, String> descendingMap() { note("descendingMap"); return backing.descendingMap(); }
        @Override public NavigableSet<String> navigableKeySet() { return backing.navigableKeySet(); }
        @Override public NavigableSet<String> descendingKeySet() { return backing.descendingKeySet(); }
        @Override public NavigableMap<String, String> subMap(String a, boolean ai, String b, boolean bi) { return backing.subMap(a, ai, b, bi); }
        @Override public NavigableMap<String, String> headMap(String k, boolean i) { return backing.headMap(k, i); }
        @Override public NavigableMap<String, String> tailMap(String k, boolean i) { return backing.tailMap(k, i); }
        @Override public SortedMap<String, String> subMap(String a, String b) { return backing.subMap(a, b); }
        @Override public SortedMap<String, String> headMap(String k) { return backing.headMap(k); }
        @Override public SortedMap<String, String> tailMap(String k) { return backing.tailMap(k); }
    }

    static void navigable() {
        System.out.println("## NavigableMap");
        for (String label : new String[] {"reversed", "putFirst", "putLast"}) {
            LogNavigableMap m = new LogNavigableMap();
            log.setLength(0);
            String result;
            try {
                result = String.valueOf(switch (label) {
                    case "reversed" -> m.reversed();
                    case "putFirst" -> m.putFirst("a", "A");
                    default -> m.putLast("z", "Z");
                });
            } catch (RuntimeException e) {
                result = e.getClass().getSimpleName();
            }
            System.out.println(label + " -> " + result + " | " + log + " | " + m.backing);
        }
    }

    public static void main(String[] args) {
        run("Map", () -> { LogMap m = new LogMap(); fill(m); return m; });
        run("ConcurrentMap", () -> { LogConcurrentMap m = new LogConcurrentMap(); fill(m); return m; });
        navigable();
    }
}
