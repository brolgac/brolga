import java.util.AbstractCollection;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * Where this library's CopyOnWriteArrayList does what the documentation says, or what follows
 * from it, and OpenJDK 25 does something else. The test holds the expected lines; the JVM prints
 * a different outcome for each.
 */
public class CopyOnWriteDifferences {
    static CopyOnWriteArrayList<Object> list;
    static Runnable during;

    record Key(int id) {
        @Override
        public boolean equals(Object o) {
            Runnable now = during;
            during = null;
            if (now != null) {
                now.run();
            }
            return o instanceof Key k && k.id == id;
        }

        @Override
        public String toString() {
            return "K" + id;
        }
    }

    static void fresh() {
        list = new CopyOnWriteArrayList<>();
        for (int i = 0; i < 4; i++) {
            list.add(new Key(i));
        }
    }

    static void show(String label, Supplier<Object> step) {
        String outcome;
        try {
            outcome = String.valueOf(step.get());
        } catch (RuntimeException e) {
            outcome = e.getClass().getName();
        }
        during = null;
        System.out.println(label + ": " + outcome + " " + list);
    }

    public static void main(String[] args) {
        // remove(Object) removes an element equal to its argument, also through a reversed view
        // whose search changed the list.
        fresh();
        during = () -> list.add(0, new Key(9));
        show("reversed remove while equals adds in front", () -> list.reversed().remove(new Key(1)));
        fresh();
        during = () -> list.remove(new Key(1));
        show("reversed remove while equals removes it", () -> list.reversed().remove(new Key(1)));

        // toArray(T[]) fills an array that is large enough and puts null after the last element.
        fresh();
        show("reversed toArray into a larger array", () -> {
            Object[] large = {1, 2, 3, 4, 5, 6};
            Object[] filled = list.reversed().toArray(large);
            return (filled == large) + " " + Arrays.toString(large);
        });

        // addAll(int, Collection) checks its index whatever the collection holds.
        show("reversed addAll of nothing at a bad index", () -> list.reversed().addAll(7, List.of()));

        // A sublist fails once the list changed behind it, in every call.
        show("reversed sublist addAll of nothing after the list grew", () -> {
            List<Object> view = list.subList(1, 3).reversed();
            list.add(new Key(4));
            return view.addAll(List.of());
        });
        // A sublist is as large as its range, also after a function it gave to replaceAll or sort
        // added through it and was written over.
        fresh();
        show("sublist replaceAll while the function adds to the sublist", () -> {
            List<Object> sub = list.subList(2, 3);
            sub.replaceAll(e -> { sub.add("extra"); return e; });
            return sub.size() + " " + sub + " " + sub.getLast();
        });
        fresh();
        show("sublist sort while the comparator clears the sublist", () -> {
            List<Object> sub = list.subList(1, 3);
            sub.sort((a, b) -> { sub.clear(); return ((Key) b).id() - ((Key) a).id(); });
            return sub.size() + " " + sub + " " + sub.reversed().getFirst();
        });
        fresh();
        show("sublist addAll while toArray adds to the list", () -> {
            Collection<Object> adding = new AbstractCollection<Object>() {
                @Override
                public Iterator<Object> iterator() {
                    return List.<Object>of(new Key(7)).iterator();
                }

                @Override
                public int size() {
                    return 1;
                }

                @Override
                public Object[] toArray() {
                    list.add(0, new Key(9));
                    return new Object[] {new Key(7)};
                }
            };
            return list.subList(1, 3).addAll(adding);
        });
    }
}
