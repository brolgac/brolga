import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Collector;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

// Collectors.toCollection, toSet, toMap and groupingBy: results, result classes, characteristics,
// null keys and values, duplicate keys, merge functions, map factories and downstream collectors.
public class CollectorsGrouping {
    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (NullPointerException e) {

            // Messages that name a JDK local or field differ by implementation, so only the class shows.
            String message = e.getMessage();
            System.out.println(label + ": threw NullPointerException"
                    + (message == null || message.startsWith("Cannot") ? "" : ": " + message));
        } catch (RuntimeException e) {
            System.out.println(label + ": threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        List<String> words = List.of("pear", "fig", "apple", "kiwi", "plum", "date", "banana");
        show("toSet", () -> new TreeSet<>(words.stream().collect(Collectors.toSet())));
        show("toSet class", () -> words.stream().collect(Collectors.toSet()).getClass().getName());
        show("toSet chars", () -> Collectors.toSet().characteristics());
        show("toSet nulls", () -> Stream.of("a", null, "a").collect(Collectors.toSet()).size());
        show("toSet empty", () -> Stream.<String>empty().collect(Collectors.toSet()));
        show("toCollection", () -> words.stream().collect(Collectors.toCollection(TreeSet::new)));
        show("toCollection deque", () -> words.stream().collect(Collectors.toCollection(ArrayDeque::new)).peekLast());
        show("toCollection chars", () -> Collectors.toCollection(ArrayList::new).characteristics());
        show("toCollection null", () -> Collectors.toCollection(null) == null);
        show("toCollection null use", () -> Stream.of(1).collect(Collectors.toCollection(null)));
        show("toCollection supplier null", () -> Stream.of(1).collect(Collectors.toCollection(() -> null)));
        show("toMap", () -> new TreeMap<>(words.stream().collect(Collectors.toMap(w -> w, String::length))));
        show("toMap class", () -> words.stream().collect(Collectors.toMap(w -> w, String::length)).getClass().getName());
        show("toMap chars", () -> Collectors.toMap(w -> w, w -> w).characteristics());
        show("toMap dup", () -> words.stream().collect(Collectors.toMap(String::length, w -> w)));
        show("toMap null key", () -> Stream.of("a", "bb").collect(Collectors.toMap(w -> w.length() == 1 ? null : w, w -> w)));
        show("toMap null value", () -> Stream.of("a", "bb").collect(Collectors.toMap(w -> w, w -> w.length() == 1 ? null : w)));
        show("toMap null mapper", () -> Collectors.toMap(null, w -> w) == null);
        show("toMap empty", () -> Stream.<String>empty().collect(Collectors.toMap(w -> w, w -> w)));
        show("toMap mutable", () -> {
            Map<String, Integer> m = Stream.of("a").collect(Collectors.toMap(w -> w, String::length));
            m.put("b", 2);
            return m.size();
        });
        show("toMap merge", () -> new TreeMap<>(words.stream().collect(Collectors.toMap(String::length, w -> w, (a, b) -> a + "+" + b))));
        show("toMap merge null value", () -> Stream.of("a", "bb").collect(Collectors.toMap(w -> w, w -> w.length() == 1 ? null : w, (a, b) -> a)));
        show("toMap merge to null", () -> Stream.of("a", "b", "c", "dd").collect(Collectors.toMap(String::length, w -> w, (a, b) -> a.equals("a") ? null : a + b)));
        show("toMap merge chars", () -> Collectors.toMap(w -> w, w -> w, (a, b) -> a).characteristics());
        show("toMap factory", () -> words.stream().collect(Collectors.toMap(String::length, w -> w, (a, b) -> a + "+" + b, TreeMap::new)));
        show("toMap factory linked", () -> words.stream().collect(Collectors.toMap(w -> w.charAt(0), w -> 1, Integer::sum, LinkedHashMap::new)));
        show("toMap factory chars", () -> Collectors.toMap(w -> w, w -> w, (a, b) -> a, TreeMap::new).characteristics());
        show("toMap null factory", () -> Collectors.toMap(w -> w, w -> w, (a, b) -> a, null) == null);
        show("groupingBy", () -> new TreeMap<>(words.stream().collect(Collectors.groupingBy(String::length))));
        show("groupingBy class", () -> words.stream().collect(Collectors.groupingBy(String::length)).getClass().getName() + " "
                + words.stream().collect(Collectors.groupingBy(String::length)).get(4).getClass().getName());
        show("groupingBy chars", () -> Collectors.groupingBy(w -> w).characteristics());
        show("groupingBy null key", () -> Stream.of("a", "bb").collect(Collectors.groupingBy(w -> w.length() == 1 ? null : w)));
        show("groupingBy toCollection", () -> new TreeMap<>(words.stream().collect(Collectors.groupingBy(w -> w.charAt(0), Collectors.toCollection(TreeSet::new)))));
        show("groupingBy toSet", () -> new TreeMap<>(words.stream().collect(Collectors.groupingBy(String::length, Collectors.toSet()))).keySet());
        show("groupingBy joining", () -> new TreeMap<>(words.stream().collect(Collectors.groupingBy(String::length, Collectors.joining("|")))));
        show("groupingBy joining chars", () -> Collectors.groupingBy(w -> w, Collectors.joining("|")).characteristics());
        show("groupingBy unmodifiable", () -> new TreeMap<>(words.stream().collect(Collectors.groupingBy(String::length, Collectors.toUnmodifiableList()))));
        show("groupingBy factory", () -> words.stream().collect(Collectors.groupingBy(String::length, TreeMap::new, Collectors.toList())));
        show("groupingBy factory chars", () -> Collectors.groupingBy(w -> w, TreeMap::new, Collectors.toList()).characteristics());
        show("groupingBy nested", () -> words.stream().collect(Collectors.groupingBy(String::length, TreeMap::new,
                Collectors.groupingBy(w -> w.charAt(0), TreeMap::new, Collectors.toList()))));
        show("groupingBy toMap", () -> words.stream().collect(Collectors.groupingBy(String::length, TreeMap::new,
                Collectors.toMap(w -> w, w -> w.charAt(0), (a, b) -> a, TreeMap::new))));
        show("groupingBy null classifier", () -> Collectors.groupingBy(null) == null);
        show("groupingBy null downstream", () -> Collectors.groupingBy(w -> w, (Collector<Object, ?, ?>) null) == null);
        show("groupingBy null factory", () -> Collectors.groupingBy(w -> w, null, Collectors.toList()) == null);
        show("groupingBy null factory use", () -> Stream.of("a").collect(Collectors.groupingBy(w -> w, null, Collectors.toList())));
        show("groupingBy empty", () -> Stream.<String>empty().collect(Collectors.groupingBy(String::length)));
        show("groupingBy mutable", () -> {
            Map<Integer, List<String>> m = Stream.of("a").collect(Collectors.groupingBy(String::length));
            m.get(1).add("z");
            return m;
        });
        show("ints by remainder", () -> IntStream.range(0, 10).boxed()
                .collect(Collectors.groupingBy(i -> i % 3, TreeMap::new, Collectors.toCollection(ArrayList::new))));
    }
}
