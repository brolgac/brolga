import java.util.*;
import java.util.function.Supplier;

/** Collections.sort defers to List.sort, so it changes the modification count and reaches overrides. */
public class CollectionsSort {
    /** A list that records the comparator its sort receives. */
    static final class Recording extends AbstractList<String> {
        private final List<String> items = new ArrayList<>(List.of("b", "a"));
        String sortedWith = "never";

        @Override
        public String get(int index) {
            return items.get(index);
        }

        @Override
        public int size() {
            return items.size();
        }

        @Override
        public void sort(Comparator<? super String> c) {
            sortedWith = c == null ? "null" : "a comparator";
            items.sort(c);
        }
    }

    static void run(String label, Runnable r) {
        try {
            r.run();
            System.out.println(label + ": ok");
        } catch (RuntimeException e) {
            System.out.println(label + ": " + e.getClass().getSimpleName());
        }
    }

    static List<Integer> fill(List<Integer> l) {
        l.addAll(List.of(3, 1, 2));
        return l;
    }

    public static void main(String[] args) {
        Map<String, Supplier<List<Integer>>> mutable = new LinkedHashMap<>();
        mutable.put("ArrayList", () -> fill(new ArrayList<>()));
        mutable.put("LinkedList", () -> fill(new LinkedList<>()));
        mutable.put("Vector", () -> fill(new Vector<>()));
        for (Map.Entry<String, Supplier<List<Integer>>> e : mutable.entrySet()) {
            String name = e.getKey();
            run(name + " sorted", () -> {
                List<Integer> l = e.getValue().get();
                Collections.sort(l);
                System.out.print(l + " ");
            });
            run(name + " iterator after Collections.sort", () -> {
                List<Integer> l = e.getValue().get();
                Iterator<Integer> it = l.iterator();
                it.next();
                Collections.sort(l);
                it.next();
            });
            run(name + " subList after Collections.sort", () -> {
                List<Integer> l = e.getValue().get();
                List<Integer> sub = l.subList(0, 2);
                Collections.sort(l, Comparator.reverseOrder());
                sub.size();
            });
        }

        run("Arrays.asList", () -> {
            Integer[] a = {3, 1, 2};
            Collections.sort(Arrays.asList(a), Comparator.reverseOrder());
            System.out.print(Arrays.toString(a) + " ");
        });
        run("List.of() empty", () -> Collections.sort(List.<Integer>of()));
        run("List.of(1, 2) already sorted", () -> Collections.sort(List.of(1, 2)));
        run("List.of(2, 1)", () -> Collections.sort(List.of(2, 1)));
        run("unmodifiableList empty", () -> Collections.sort(Collections.unmodifiableList(new ArrayList<Integer>())));
        run("unmodifiableList", () -> Collections.sort(Collections.unmodifiableList(fill(new ArrayList<>()))));
        run("emptyList", () -> Collections.sort(Collections.<Integer>emptyList()));
        run("singletonList", () -> Collections.sort(Collections.singletonList(1)));
        run("checkedList", () -> {
            List<Integer> l = Collections.checkedList(fill(new ArrayList<>()), Integer.class);
            Collections.sort(l);
            System.out.print(l + " ");
        });
        run("stable with a comparator", () -> {
            List<String> l = new LinkedList<>(List.of("bb", "a", "cc", "d", "ee"));
            Collections.sort(l, Comparator.comparingInt(String::length));
            System.out.print(l + " ");
        });
        Recording r = new Recording();
        Collections.sort(r);
        System.out.println("override reached: " + r.sortedWith + " " + r);
        Recording r2 = new Recording();
        Collections.sort(r2, Comparator.reverseOrder());
        System.out.println("override reached: " + r2.sortedWith + " " + r2);
    }
}
