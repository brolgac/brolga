import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Spliterator;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Supplier;

/**
 * CopyOnWriteArraySet on one thread: every public method, the documented exceptions, an iterator
 * and a spliterator that keep the elements they were made with, equality with other sets, and
 * callbacks that change the set or throw while it works. An exception prints as its class.
 */
public class CopyOnWriteSets {
    static CopyOnWriteArraySet<Object> set;
    /** What the next equals of a Key does, once. */
    static Runnable during;
    /** What every equals of a Key does, each time. */
    static Runnable always;
    static int made;

    static final class Key {
        final int id;

        Key(int id) {
            this.id = id;
        }

        @Override
        public boolean equals(Object o) {
            Runnable now = during;
            during = null;
            if (now != null) {
                now.run();
            }
            if (always != null) {
                always.run();
            }
            return o instanceof Key k && k.id == id;
        }

        @Override
        public int hashCode() {
            return id;
        }

        @Override
        public String toString() {
            return "K" + id;
        }
    }

    static void show(String label, Supplier<Object> step) {
        String outcome;
        try {
            Object result = step.get();
            outcome = result instanceof Object[] array ? Arrays.toString(array) : String.valueOf(result);
        } catch (RuntimeException e) {
            outcome = e.getClass().getName();
        }
        during = null;
        always = null;
        System.out.println(label + ": " + outcome + " " + set);
    }

    static void fresh(int count) {
        set = new CopyOnWriteArraySet<>();
        for (int i = 0; i < count; i++) {
            set.add(new Key(i));
        }
    }

    static List<Object> keys(int... ids) {
        List<Object> keys = new ArrayList<>();
        for (int id : ids) {
            keys.add(new Key(id));
        }
        return keys;
    }

    /** A set whose iterator gives these elements, repeats and all. */
    static Set<Object> giving(int claimed, int... ids) {
        List<Object> elements = keys(ids);
        return new AbstractSet<Object>() {
            @Override
            public Iterator<Object> iterator() {
                return elements.iterator();
            }

            @Override
            public int size() {
                return claimed;
            }
        };
    }

    public static void main(String[] args) {
        members();
        bulk();
        reads();
        equality();
        callbacks();
    }

    static void members() {
        System.out.println("== members");
        show("of a list with repeats", () -> new CopyOnWriteArraySet<>(Arrays.asList(1, 2, 1, null, null, 3)));
        show("of null", () -> new CopyOnWriteArraySet<>(null));
        show("of another", () -> new CopyOnWriteArraySet<>(new CopyOnWriteArraySet<>(List.of(3, 1, 2))));
        show("of a linked set", () -> new CopyOnWriteArraySet<>(new LinkedHashSet<>(List.of(3, 1, 2))));
        show("of a copy-on-write list", () -> new CopyOnWriteArraySet<>(new CopyOnWriteArrayList<>(List.of(3, 1, 3))));
        fresh(3);
        show("add", () -> set.add(new Key(7)) + " " + set.add(new Key(1)));
        show("add null", () -> set.add(null) + " " + set.add(null));
        show("contains", () -> set.contains(new Key(7)) + " " + set.contains(new Key(8)) + " " + set.contains(null) + " " + set.contains("x"));
        show("remove", () -> set.remove(new Key(0)) + " " + set.remove(new Key(0)) + " " + set.remove(null) + " " + set.remove(null));
        show("size", () -> set.size() + " " + set.isEmpty());
        show("clear", () -> { set.clear(); return set.size() + " " + set.isEmpty(); });
        show("interfaces", () -> (set instanceof java.io.Serializable) + " " + (set instanceof Cloneable));
    }

    static void bulk() {
        System.out.println("== bulk");
        fresh(3);
        show("addAll", () -> set.addAll(keys(1, 8, 8, 9)));
        show("addAll none", () -> set.addAll(keys(1)) + " " + set.addAll(List.of()) + " " + set.addAll(set));
        show("addAll null", () -> set.addAll(null));
        show("containsAll", () -> set.containsAll(keys(1, 8)) + " " + set.containsAll(keys(1, 80)) + " "
                + set.containsAll(List.of()) + " " + set.containsAll(set));
        show("containsAll null", () -> set.containsAll(null));
        show("removeAll", () -> set.removeAll(keys(1, 55)) + " " + set.removeAll(List.of()) + " " + set.removeAll(keys(55)));
        show("removeAll null", () -> set.removeAll(null));
        show("retainAll", () -> set.retainAll(keys(2, 8, 9)) + " " + set.retainAll(set));
        show("retainAll null", () -> set.retainAll(null));
        show("removeIf", () -> set.removeIf(e -> ((Key) e).id == 8) + " " + set.removeIf(e -> false));
        show("removeIf null", () -> set.removeIf(null));
        show("removeAll itself", () -> set.removeAll(set));
        show("null arguments when empty", () -> {
            String outcome = "";
            for (Runnable call : List.<Runnable>of(() -> set.removeAll(null), () -> set.retainAll(null),
                    () -> set.removeIf(null), () -> set.forEach(null), () -> set.containsAll(null))) {
                try {
                    call.run();
                    outcome += "returned ";
                } catch (NullPointerException e) {
                    outcome += "NullPointerException ";
                }
            }
            return outcome;
        });
    }

    static void reads() {
        System.out.println("== reads");
        fresh(3);
        show("forEach", () -> {
            StringBuilder seen = new StringBuilder();
            set.forEach(seen::append);
            return seen;
        });
        show("forEach that changes the set", () -> {
            StringBuilder seen = new StringBuilder();
            set.forEach(e -> { seen.append(e); set.remove(e); set.add(new Key(((Key) e).id + 10)); });
            return seen;
        });
        show("toArray", () -> set.toArray());
        show("toArray larger", () -> {
            Object[] large = {1, 2, 3, 4, 5};
            return Arrays.toString(set.toArray(large)) + " " + (set.toArray(large) == large);
        });
        show("toArray too small", () -> set.toArray(new Key[0]).getClass().getSimpleName() + " " + set.toArray(new Key[0]).length);
        show("toArray wrong type", () -> set.toArray(new String[0]));
        show("toArray(IntFunction)", () -> set.toArray(Key[]::new).length);
        show("iterator", () -> {
            Iterator<Object> it = set.iterator();
            set.add(new Key(100));
            set.remove(new Key(10));
            return "" + it.next() + it.next() + it.next() + " " + it.hasNext();
        });
        show("iterator remove", () -> {
            Iterator<Object> it = set.iterator();
            it.next();
            it.remove();
            return "removed";
        });
        show("iterator at the end", () -> new CopyOnWriteArraySet<>().iterator().next());
        show("spliterator", () -> {
            Spliterator<Object> s = set.spliterator();
            set.add(new Key(101));
            StringBuilder seen = new StringBuilder();
            seen.append(s.characteristics()).append(' ').append(s.estimateSize()).append(' ').append(s.getExactSizeIfKnown()).append(' ');
            Spliterator<Object> half = s.trySplit();
            half.forEachRemaining(seen::append);
            seen.append('|');
            s.forEachRemaining(seen::append);
            return seen;
        });
        show("stream", () -> {
            var stream = set.stream();
            set.add(new Key(102));
            return stream.toList() + " " + set.stream().spliterator().characteristics() + " "
                    + set.stream().peek(e -> System.out.println("peeked " + e)).count() + " "
                    + set.parallelStream().map(Object::toString).toList();
        });
        show("toString", () -> set.toString() + " " + new CopyOnWriteArraySet<>());
        show("toString of a set that holds itself", () -> {
            CopyOnWriteArraySet<Object> self = new CopyOnWriteArraySet<>();
            self.add(self);
            self.add(1);
            return self.toString();
        });
        show("hashCode", () -> (set.hashCode() == new HashSet<>(set).hashCode()) + " " + new CopyOnWriteArraySet<>().hashCode()
                + " " + new CopyOnWriteArraySet<>(Arrays.asList(null, 5, 7)).hashCode());
    }

    static void equality() {
        System.out.println("== equality");
        fresh(3);
        show("equals", () -> set.equals(new HashSet<>(set)) + " " + new HashSet<>(set).equals(set) + " " + set.equals(set) + " "
                + set.equals(null) + " " + set.equals(new ArrayList<>(set)) + " " + set.equals(new CopyOnWriteArraySet<>(set))
                + " " + set.equals(new LinkedHashSet<>(keys(2, 1, 0))));
        show("smaller and larger", () -> set.equals(new LinkedHashSet<>(keys(0, 1))) + " " + set.equals(new LinkedHashSet<>(keys(0, 1, 2, 3)))
                + " " + set.equals(new LinkedHashSet<>(keys(0, 1, 5))));
        show("an iterator that repeats", () -> set.equals(giving(3, 0, 1, 1)) + " " + set.equals(giving(3, 0, 1, 2, 0)) + " "
                + set.equals(giving(3, 2, 0, 1)));
        show("a size that is not the iterator's", () -> set.equals(giving(5, 0, 1, 2)) + " " + set.equals(giving(3, 0, 1)));
        show("empty", () -> new CopyOnWriteArraySet<>().equals(Set.of()) + " " + new CopyOnWriteArraySet<>().equals(set)
                + " " + set.equals(new CopyOnWriteArraySet<>()));
        show("nulls", () -> new CopyOnWriteArraySet<>(Arrays.asList(null, 1)).equals(new HashSet<>(Arrays.asList(1, null))));
    }

    static void callbacks() {
        System.out.println("== callbacks");
        fresh(4);
        during = () -> set.add(new Key(9));
        show("add while equals adds another", () -> set.add(new Key(5)));
        fresh(4);
        during = () -> set.add(new Key(5));
        show("add while equals adds the same", () -> set.add(new Key(5)));
        fresh(4);
        during = () -> set.clear();
        show("add what is there while equals clears", () -> set.add(new Key(2)));
        fresh(4);
        during = () -> set.clear();
        show("add what is not there while equals clears", () -> set.add(new Key(5)));
        fresh(4);
        during = () -> set.remove(new Key(2));
        show("remove while equals removes the same", () -> set.remove(new Key(2)));
        fresh(4);
        during = () -> set.add(new Key(9));
        show("remove while equals adds", () -> set.remove(new Key(2)));
        fresh(4);
        during = () -> set.add(new Key(9));
        show("addAll while equals adds", () -> set.addAll(keys(1, 5, 6, 5)));
        fresh(4);
        during = () -> set.add(new Key(9));
        show("removeAll while equals adds", () -> set.removeAll(keys(1)));
        fresh(4);
        during = () -> set.add(new Key(9));
        show("retainAll while equals adds", () -> set.retainAll(keys(1)));
        fresh(4);
        show("removeIf while the test adds", () -> set.removeIf(e -> set.add(new Key(9))));
        fresh(4);
        show("removeIf while the test removes", () -> set.removeIf(e -> set.remove(new Key(3)) && false));
        fresh(4);
        during = () -> set.add(new Key(9));
        show("contains while equals adds it", () -> set.contains(new Key(9)));
        fresh(4);
        during = () -> set.add(new Key(9));
        show("containsAll while equals adds one", () -> set.containsAll(keys(0, 9)));
        fresh(4);
        during = () -> set.add(new Key(9));
        show("equals while equals adds", () -> set.equals(new LinkedHashSet<>(keys(0, 1, 2, 3))));
        fresh(4);
        during = () -> set.add(new Key(9));
        show("equals a larger set while equals adds", () -> set.equals(new LinkedHashSet<>(keys(0, 1, 2, 3, 9))));
        fresh(4);
        during = () -> set.remove(new Key(3));
        show("equals a smaller set while equals removes", () -> set.equals(new LinkedHashSet<>(keys(0, 1, 2))));
        fresh(4);
        always = () -> { set.add("passing"); set.remove("passing"); };
        show("add while each equals adds and removes", () -> set.add(new Key(5)));
        fresh(4);
        always = () -> { set.add("passing"); set.remove("passing"); };
        show("remove while each equals adds and removes", () -> set.remove(new Key(2)));
        fresh(4);
        always = () -> set.add("x" + made++);
        show("add while each equals adds", () -> set.add(new Key(5)));
        fresh(4);
        made = 0;
        always = () -> set.add("y" + made++);
        show("remove while each equals adds", () -> set.remove(new Key(2)));
        fresh(4);
        during = () -> { throw new IllegalStateException(); };
        show("add while equals throws", () -> set.add(new Key(5)));
        fresh(4);
        during = () -> { throw new IllegalStateException(); };
        show("addAll while equals throws", () -> set.addAll(keys(7, 1)));
        fresh(4);
        during = () -> { throw new IllegalStateException(); };
        show("remove while equals throws", () -> set.remove(new Key(2)));
        fresh(4);
        during = () -> { throw new IllegalStateException(); };
        show("removeAll while equals throws", () -> set.removeAll(keys(2)));
        fresh(4);
        show("removeIf while the test throws", () -> set.removeIf(e -> { if (((Key) e).id == 2) { throw new IllegalStateException(); } return true; }));
        show("the set still works", () -> set.add(new Key(4)) + " " + set.remove(new Key(0)) + " " + set.removeIf(e -> ((Key) e).id == 1));
    }
}
