import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;

// Calls every method of keySet(), values() and entrySet() on the unmodifiable maps of Map.of
// (0, 1, 2 and 10 pairs), Map.ofEntries and Map.copyOf (0, 1, 2 and 11 entries), with null, absent and present arguments, and mutators that
// would and would not change the map. Their Javadoc says only that mutators may throw
// UnsupportedOperationException, so classlib's views follow this output on OpenJDK 25.
// Iteration order of these maps changes between JVM runs, so nothing printed depends on it.
//
// Run: java tests/probes/MapOfViews.java
public class MapOfViews {
    static String outcome(Supplier<Object> body) {
        try {
            Object v = body.get();
            if (v instanceof Object[] a) {
                return "array" + a.length + ":" + a.getClass().getComponentType().getSimpleName();
            }
            return String.valueOf(v);
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    static Object done(Runnable r) {
        r.run();
        return "done";
    }

    static Map<Integer, Integer> sized(int n) {
        Map<Integer, Integer> m = new HashMap<>();
        for (int i = 1; i <= n; i++) {
            m.put(i, i * 10);
        }
        return m;
    }

    static Map<Integer, Integer> mapOf(int n) {
        return switch (n) {
            case 0 -> Map.of();
            case 1 -> Map.of(1, 10);
            case 2 -> Map.of(1, 10, 2, 20);
            default -> Map.of(1, 10, 2, 20, 3, 30, 4, 40, 5, 50, 6, 60, 7, 70, 8, 80, 9, 90, 10, 100);
        };
    }

    @SuppressWarnings("unchecked")
    static Map<Integer, Integer> ofEntries(int n) {
        return Map.ofEntries(sized(n).entrySet().stream().map(e -> Map.entry(e.getKey(), e.getValue())).toArray(Map.Entry[]::new));
    }

    /** Sorted, so the line does not depend on iteration order. */
    static String sorted(Collection<?> c) {
        List<String> parts = new ArrayList<>();
        for (Object o : c) {
            parts.add(String.valueOf(o));
        }
        parts.sort(null);
        return parts.toString();
    }

    static void collection(String label, Collection<Object> c, Object present, Object absent) {
        List<Object> withNull = Arrays.asList(present, null);
        System.out.println(label + " size " + outcome(c::size)
                + " isEmpty " + outcome(c::isEmpty)
                + " sorted " + outcome(() -> sorted(c))
                + " hashCodeOk " + outcome(() -> c instanceof Set<?> ? c.hashCode() == new java.util.HashSet<>(c).hashCode() : "n/a")
                + " equalsCopy " + outcome(() -> c instanceof Set<?> ? c.equals(new java.util.HashSet<>(c)) : c.equals(new ArrayList<>(c))));
        System.out.println(label + " contains present " + outcome(() -> c.contains(present))
                + " absent " + outcome(() -> c.contains(absent))
                + " null " + outcome(() -> c.contains(null))
                + " other " + outcome(() -> c.contains("s")));
        System.out.println(label + " containsAll empty " + outcome(() -> c.containsAll(List.of()))
                + " present " + outcome(() -> c.containsAll(List.of(present)))
                + " absent " + outcome(() -> c.containsAll(List.of(absent)))
                + " withNull " + outcome(() -> c.containsAll(withNull))
                + " null " + outcome(() -> c.containsAll(null)));
        System.out.println(label + " toArray " + outcome(c::toArray)
                + " toArray(0) " + outcome(() -> c.toArray(new Object[0]))
                + " toArray(big) " + outcome(() -> {
                    Object[] a = new Object[20];
                    Arrays.fill(a, "x");
                    Object[] r = c.toArray(a);
                    return (r == a) + " " + r[c.size()];
                })
                + " toArray(null) " + outcome(() -> c.toArray((Object[]) null))
                + " toArray(gen) " + outcome(() -> c.toArray(Object[]::new))
                + " toArray(nullgen) " + outcome(() -> c.toArray((java.util.function.IntFunction<Object[]>) null)));
        System.out.println(label + " add present " + outcome(() -> c.add(present))
                + " absent " + outcome(() -> c.add(absent))
                + " null " + outcome(() -> c.add(null))
                + " addAll empty " + outcome(() -> c.addAll(List.of()))
                + " addAll present " + outcome(() -> c.addAll(List.of(present)))
                + " addAll null " + outcome(() -> c.addAll(null)));
        System.out.println(label + " remove present " + outcome(() -> c.remove(present))
                + " absent " + outcome(() -> c.remove(absent))
                + " null " + outcome(() -> c.remove(null))
                + " other " + outcome(() -> c.remove("s")));
        System.out.println(label + " removeAll empty " + outcome(() -> c.removeAll(List.of()))
                + " absent " + outcome(() -> c.removeAll(List.of(absent)))
                + " present " + outcome(() -> c.removeAll(List.of(present)))
                + " withNull " + outcome(() -> c.removeAll(withNull))
                + " null " + outcome(() -> c.removeAll(null)));
        System.out.println(label + " retainAll same " + outcome(() -> c.retainAll(new ArrayList<>(c)))
                + " empty " + outcome(() -> c.retainAll(List.of()))
                + " withNull " + outcome(() -> c.retainAll(withNull))
                + " null " + outcome(() -> c.retainAll(null)));
        System.out.println(label + " removeIf none " + outcome(() -> c.removeIf(e -> false))
                + " all " + outcome(() -> c.removeIf(e -> true))
                + " null " + outcome(() -> c.removeIf(null))
                + " clear " + outcome(() -> done(c::clear)));
        System.out.println(label + " iterator " + outcome(() -> {
                    Iterator<Object> it = c.iterator();
                    String before = outcome(() -> done(it::remove));
                    int n = 0;
                    while (it.hasNext()) {
                        it.next();
                        n++;
                    }
                    String after = outcome(() -> done(it::remove));
                    String past = outcome(it::next);
                    return n + " remove-before " + before + " remove-after " + after + " next-past " + past;
                })
                + " forEach " + outcome(() -> {
                    int[] n = {0};
                    c.forEach(e -> n[0]++);
                    return n[0];
                })
                + " forEach(null) " + outcome(() -> done(() -> c.forEach(null)))
                + " forEachRemaining(null) " + outcome(() -> done(() -> c.iterator().forEachRemaining(null)))
                + " stream " + outcome(() -> c.stream().count())
                + " spliterator " + outcome(() -> c.spliterator().estimateSize()));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void views(String label, Map<Integer, Integer> m) {
        collection(label + " keys", (Collection) m.keySet(), 1, 99);
        collection(label + " values", (Collection) m.values(), 10, 990);
        collection(label + " entries", (Collection) m.entrySet(), Map.entry(1, 10), Map.entry(99, 990));
        Collection<Object> entries = (Collection) m.entrySet();
        System.out.println(label + " entries contains"
                + " wrongValue " + outcome(() -> entries.contains(Map.entry(1, 11)))
                + " nullKey " + outcome(() -> entries.contains(new AbstractMap.SimpleEntry<>(null, 10)))
                + " nullValue " + outcome(() -> entries.contains(new AbstractMap.SimpleEntry<>(1, null)))
                + " remove nullKey " + outcome(() -> entries.remove(new AbstractMap.SimpleEntry<>(null, 10)))
                + " setValue " + outcome(() -> m.entrySet().iterator().next().setValue(5))
                + " entryClassIsEntry " + outcome(() -> m.entrySet().iterator().next() instanceof Map.Entry<?, ?>));
    }

    public static void main(String[] args) {
        // Map.of takes at most ten pairs.
        for (int n : new int[] {0, 1, 2, 10}) {
            views("Map.of" + n, mapOf(n));
        }
        for (int n : new int[] {0, 1, 2, 11}) {
            views("ofEntries" + n, ofEntries(n));
        }
        for (int n : new int[] {0, 1, 2, 11}) {
            views("copyOf" + n, Map.copyOf(new TreeMap<>(sized(n))));
        }
    }
}
