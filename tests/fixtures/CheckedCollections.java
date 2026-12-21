import java.util.*;
import java.util.function.*;

/** Checked collections type-check every value that goes in, through every mutator, and reject null operators. */
public class CheckedCollections {
    static void run(String label, Runnable r) {
        try {
            r.run();
            System.out.println(label + ": ok");
        } catch (RuntimeException e) {
            System.out.println(label + ": " + e.getClass().getSimpleName());
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void main(String[] args) {
        Supplier<List<String>> list = () -> Collections.checkedList(new ArrayList<>(List.of("a", "b")), String.class);
        Supplier<List<String>> empty = () -> Collections.checkedList(new ArrayList<>(), String.class);
        run("list replaceAll null", () -> list.get().replaceAll(null));
        run("empty list replaceAll null", () -> empty.get().replaceAll(null));
        run("list replaceAll wrong type", () -> ((List) list.get()).replaceAll(x -> 1));
        run("list replaceAll to null", () -> {
            List<String> l = list.get();
            l.replaceAll(x -> null);
            System.out.print(l + " ");
        });
        run("list replaceAll", () -> {
            List<String> l = list.get();
            l.replaceAll(String::toUpperCase);
            System.out.print(l + " ");
        });
        run("list add wrong type", () -> ((List) list.get()).add(1));
        run("list add null", () -> list.get().add(null));
        run("list set wrong type", () -> ((List) list.get()).set(0, 1));
        run("list addAll wrong type", () -> ((List) list.get()).addAll(List.of("c", 1)));
        run("list listIterator set wrong type", () -> {
            ListIterator it = list.get().listIterator();
            it.next();
            it.set(1);
        });
        run("list listIterator add wrong type", () -> ((ListIterator) list.get().listIterator()).add(1));
        run("list subList add wrong type", () -> ((List) list.get().subList(0, 1)).add(1));
        run("list removeIf null", () -> list.get().removeIf(null));
        run("list sort", () -> {
            List<String> l = Collections.checkedList(new ArrayList<>(List.of("b", "a")), String.class);
            l.sort(null);
            System.out.print(l + " ");
        });

        Supplier<Map<String, Integer>> map = () -> Collections.checkedMap(new HashMap<>(Map.of("a", 1)), String.class, Integer.class);
        run("map replaceAll null", () -> map.get().replaceAll(null));
        run("empty map replaceAll null", () -> Collections.checkedMap(new HashMap<String, Integer>(), String.class, Integer.class).replaceAll(null));
        run("map replaceAll wrong type", () -> ((Map) map.get()).replaceAll((k, v) -> "x"));
        run("map replaceAll", () -> {
            Map<String, Integer> m = map.get();
            m.replaceAll((k, v) -> v + 1);
            System.out.print(m + " ");
        });
        run("map put wrong value", () -> ((Map) map.get()).put("b", "x"));
        run("map put wrong key", () -> ((Map) map.get()).put(2, 2));
        run("map putAll wrong value", () -> ((Map) map.get()).putAll(Map.of("b", "x")));
        run("map putIfAbsent wrong value", () -> ((Map) map.get()).putIfAbsent("b", "x"));
        run("map replace wrong value", () -> ((Map) map.get()).replace("a", "x"));
        run("map replace old new wrong value", () -> ((Map) map.get()).replace("a", 1, "x"));
        run("map compute wrong value", () -> ((Map) map.get()).compute("a", (k, v) -> "x"));
        run("map computeIfAbsent wrong value", () -> ((Map) map.get()).computeIfAbsent("b", k -> "x"));
        run("map computeIfPresent wrong value", () -> ((Map) map.get()).computeIfPresent("a", (k, v) -> "x"));
        run("map merge wrong value", () -> ((Map) map.get()).merge("a", "x", (a, b) -> b));
        run("map merge wrong result", () -> ((Map) map.get()).merge("a", 2, (a, b) -> "x"));
        run("map entry setValue wrong value", () -> {
            Map.Entry e = (Map.Entry) map.get().entrySet().iterator().next();
            e.setValue("x");
        });
        run("map entry setValue", () -> {
            Map<String, Integer> m = map.get();
            m.entrySet().iterator().next().setValue(5);
            System.out.print(m + " ");
        });
        run("map entrySet toArray entry setValue wrong value", () -> {
            Object[] es = map.get().entrySet().toArray();
            ((Map.Entry) es[0]).setValue("x");
        });
        run("map put null value", () -> map.get().put("n", null));

        run("ArrayList empty replaceAll null", () -> new ArrayList<String>().replaceAll(null));
        run("LinkedList empty replaceAll null", () -> new LinkedList<String>().replaceAll(null));
        run("HashMap empty replaceAll null", () -> new HashMap<String, Integer>().replaceAll(null));
        run("TreeMap empty replaceAll null", () -> new TreeMap<String, Integer>().replaceAll(null));
        run("LinkedHashMap empty replaceAll null", () -> new LinkedHashMap<String, Integer>().replaceAll(null));
        run("set add wrong type", () -> ((Set) Collections.checkedSet(new HashSet<>(Set.of("a")), String.class)).add(1));
        run("collection addAll wrong type", () -> ((Collection) Collections.checkedCollection(new ArrayList<>(List.of("a")), String.class)).addAll(List.of(1)));
    }
}
