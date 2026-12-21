import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Immutable sets and maps whose elements or keys hash to Integer.MIN_VALUE, where Math.abs keeps
 * the hash negative. Sizes 3, 5 and 7 do not divide 2^31, so such a hash maps to a nonzero slot;
 * size 4 does. Iteration order is not printed, since the JVM's varies between runs.
 */
public class ImmutableCollectionsMinHash {
    interface Step {
        Object run() throws Exception;
    }

    static void show(String label, Step step) {
        try {
            System.out.println(label + ": " + step.run());
        } catch (Exception e) {
            System.out.println(label + ": " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        Object[] minHash = {Long.MAX_VALUE, Long.MIN_VALUE, Integer.MIN_VALUE, "polygenelubricants", -0.0};
        for (Object k : minHash) {
            System.out.println("hash " + k + " " + k.hashCode());
        }

        show("set3 contains absent", () -> Set.of(2L, 4L, 6L).contains(Long.MAX_VALUE));
        show("set5 contains absent", () -> Set.of(1, 2, 3, 4, 5).contains(Integer.MIN_VALUE));
        show("set4 contains absent", () -> Set.of(1, 2, 3, 4).contains(Integer.MIN_VALUE));
        show("set7 contains absent string", () -> Set.of("a", "b", "c", "d", "e", "f", "g").contains("polygenelubricants"));
        for (Object k : minHash) {
            show("set3 with " + k, () -> {
                Set<Object> s = Set.of(k, "x", 7);
                return s.size() + " " + s.contains(k) + " " + s.contains("x") + " " + s.contains(7) + " " + s.contains(8);
            });
        }
        show("set all five", () -> {
            Set<Object> s = Set.of(minHash);
            int found = 0;
            for (Object k : minHash) {
                found += s.contains(k) ? 1 : 0;
            }
            return s.size() + " " + found;
        });
        show("set duplicate", () -> Set.of(Long.MAX_VALUE, 1L, Long.MAX_VALUE));
        show("set duplicate string", () -> Set.of("polygenelubricants", "q", "polygenelubricants", "r", "s"));
        show("set copyOf", () -> {
            Set<Object> s = Set.copyOf(List.of(Integer.MIN_VALUE, 7, 9, Integer.MIN_VALUE));
            return s.size() + " " + s.contains(Integer.MIN_VALUE) + " " + s.contains(9) + " " + s.contains(10);
        });
        show("set copyOf all five", () -> {
            Set<Object> s = Set.copyOf(new ArrayList<>(List.of(minHash)));
            return s.size() + " " + s.containsAll(List.of(minHash));
        });
        show("set iteration", () -> {
            TreeSet<Long> sorted = new TreeSet<>(Set.of(Long.MAX_VALUE, Long.MIN_VALUE, 0L));
            return sorted;
        });

        show("map3 get absent", () -> Map.of(1, "a", 2, "b", 3, "c").get(Integer.MIN_VALUE));
        show("map3 containsKey absent", () -> Map.of(1, "a", 2, "b", 3, "c").containsKey(Integer.MIN_VALUE));
        show("map4 get absent", () -> Map.of(1, "a", 2, "b", 3, "c", 4, "d").get(Long.MAX_VALUE));
        for (Object k : minHash) {
            show("map3 with " + k, () -> {
                Map<Object, String> m = Map.of(k, "x", 2, "b", 3, "c");
                return m.size() + " " + m.get(k) + " " + m.containsKey(k) + " " + m.get(2) + " " + m.get(4) + " " + m.containsValue("x");
            });
        }
        show("map entrySet contains", () -> {
            Map<Object, String> m = Map.of(Long.MAX_VALUE, "x", 2, "b", 3, "c");
            return m.entrySet().contains(Map.entry(Long.MAX_VALUE, "x")) + " " + m.entrySet().contains(Map.entry(Long.MAX_VALUE, "y")) + " "
                    + m.entrySet().contains(Map.entry(Long.MIN_VALUE, "x"));
        });
        show("map duplicate key", () -> Map.of(Long.MAX_VALUE, "x", 2, "b", Long.MAX_VALUE, "c"));
        show("map ofEntries", () -> {
            Map<Object, String> m = Map.ofEntries(Map.entry(Integer.MIN_VALUE, "x"), Map.entry("polygenelubricants", "y"), Map.entry(6, "z"));
            return m.size() + " " + m.get(Integer.MIN_VALUE) + " " + m.get("polygenelubricants") + " " + m.get(6) + " " + m.get(Long.MIN_VALUE);
        });
        show("map ofEntries duplicate", () -> Map.ofEntries(Map.entry(-0.0, "x"), Map.entry(5, "y"), Map.entry(-0.0, "z")));
        show("map copyOf", () -> {
            Map<Object, String> m = Map.copyOf(new HashMap<>(Map.of(Integer.MIN_VALUE, "x", 5, "y", 6, "z")));
            return m.size() + " " + m.get(Integer.MIN_VALUE) + " " + m.containsKey(5) + " " + m.get(7);
        });
        show("map copyOf all five", () -> {
            Map<Object, Integer> source = new HashMap<>();
            for (int i = 0; i < minHash.length; i++) {
                source.put(minHash[i], i);
            }
            Map<Object, Integer> m = Map.copyOf(source);
            int sum = 0;
            for (Object k : minHash) {
                sum += m.get(k);
            }
            return m.size() + " " + sum;
        });
        show("map iteration", () -> new TreeMap<>(Map.of(Long.MAX_VALUE, "x", Long.MIN_VALUE, "y", 0L, "z")));
    }
}
