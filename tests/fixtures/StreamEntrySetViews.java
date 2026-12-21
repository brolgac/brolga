import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The entry sets of unmodifiable and checked maps stream the wrapped entry set's spliterator(), not
 * its iterator().
 */
public class StreamEntrySetViews {
    /** An entry set whose spliterator() yields other entries than its iterator(). */
    static final class Split extends TreeMap<String, Integer> {
        @Override
        public Set<Map.Entry<String, Integer>> entrySet() {
            return new AbstractSet<>() {
                @Override
                public Iterator<Map.Entry<String, Integer>> iterator() {
                    return List.of(Map.entry("iterator", 1)).iterator();
                }

                @Override
                public Spliterator<Map.Entry<String, Integer>> spliterator() {
                    return List.<Map.Entry<String, Integer>>of(new AbstractMap.SimpleEntry<>("spliterator", 2))
                            .spliterator();
                }

                @Override
                public int size() {
                    return 1;
                }
            };
        }
    }

    static void report(String label, Set<Map.Entry<String, Integer>> entries) {
        System.out.println(label);
        System.out.println("  " + entries.stream().toList() + " " + entries.parallelStream().toList()
                + " " + entries.stream().count() + " " + entries.stream().findFirst().orElse(null));
        List<Object> seen = new ArrayList<>();
        entries.spliterator().forEachRemaining(seen::add);
        System.out.println("  " + seen + " " + entries.spliterator().characteristics());
        for (Map.Entry<String, Integer> entry : entries) {
            System.out.println("  iterated " + entry);
        }
    }

    static void write(Stream<Map.Entry<String, Integer>> entries) {
        try {
            entries.forEach(entry -> entry.setValue(9));
            System.out.println("  set");
        } catch (RuntimeException e) {
            System.out.println("  " + e.getClass().getSimpleName());
        }
    }

    public static void main(String[] args) {
        report("unmodifiableMap", Collections.unmodifiableMap(new Split()).entrySet());
        report("unmodifiableSortedMap", Collections.unmodifiableSortedMap(new Split()).entrySet());
        report("unmodifiableNavigableMap", Collections.unmodifiableNavigableMap(new Split()).entrySet());
        report("checkedMap", Collections.checkedMap(new Split(), String.class, Integer.class).entrySet());

        for (Map<String, Integer> inner : List.<Map<String, Integer>>of(new HashMap<>(), new TreeMap<>(), new LinkedHashMap<>())) {
            inner.put("b", 2);
            inner.put("a", 1);
            report("unmodifiable " + inner.getClass().getSimpleName(), Collections.unmodifiableMap(inner).entrySet());
            write(Collections.unmodifiableMap(inner).entrySet().stream());
            report("checked " + inner.getClass().getSimpleName(),
                    Collections.checkedMap(inner, String.class, Integer.class).entrySet());
            write(Collections.checkedMap(inner, String.class, Integer.class).entrySet().stream());
            System.out.println("  " + inner);
        }

        Map<String, Integer> changing = new HashMap<>(Map.of("a", 1, "b", 2, "c", 3));
        Set<Map.Entry<String, Integer>> checked =
                Collections.checkedMap(changing, String.class, Integer.class).entrySet();
        int[] visited = {0};
        Consumer<Object> add = entry -> {
            if (visited[0]++ == 0) {
                changing.put("d", 4);
            }
        };
        try {
            checked.stream().forEach(add);
        } catch (ConcurrentModificationException e) {
            System.out.println("changed " + visited[0]);
        }
    }
}
