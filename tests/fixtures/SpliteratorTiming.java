import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;
import java.util.Spliterator;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * How many elements a spliterator or stream hands out around a change before it throws, and which
 * views of a tree bind when the stream is made.
 */
public class SpliteratorTiming {
    static String run(Supplier<Object> action) {
        try {
            return String.valueOf(action.get());
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    static String run(List<Object> seen, Runnable action) {
        String outcome = run(() -> {
            action.run();
            return "ok";
        });
        return outcome + seen;
    }

    static <C extends Collection<Integer>> C fill(C c, int n) {
        for (int i = 1; i <= n; i++) {
            c.add(i);
        }
        return c;
    }

    static void linked(String label, Consumer<LinkedList<Integer>> change) {
        LinkedList<Integer> a = fill(new LinkedList<>(), 4);
        List<Object> during = new ArrayList<>();
        String whole = run(during, () -> a.spliterator().forEachRemaining(x -> {
            during.add(x);
            if (during.size() == 1) {
                change.accept(a);
            }
        }));

        LinkedList<Integer> b = fill(new LinkedList<>(), 4);
        List<Object> one = new ArrayList<>();
        Spliterator<Integer> sb = b.spliterator();
        String inside = run(one, () -> sb.tryAdvance(x -> {
            one.add(x);
            change.accept(b);
        }));

        LinkedList<Integer> c = fill(new LinkedList<>(), 4);
        List<Object> two = new ArrayList<>();
        Spliterator<Integer> sc = c.spliterator();
        sc.tryAdvance(two::add);
        change.accept(c);
        String next = run(two, () -> sc.tryAdvance(two::add));

        LinkedList<Integer> d = fill(new LinkedList<>(), 4);
        List<Object> rest = new ArrayList<>();
        Spliterator<Integer> sd = d.spliterator();
        sd.tryAdvance(rest::add);
        change.accept(d);
        String after = run(rest, () -> sd.forEachRemaining(rest::add));

        System.out.println(label + ": " + whole + " | " + inside + " | " + next + " | " + after);
    }

    /** An ArrayDeque, bound, then changed, then drained. */
    static void deque(String label, int capacity, int taken, Consumer<ArrayDeque<Integer>> change) {
        ArrayDeque<Integer> d = fill(new ArrayDeque<>(capacity), 4);
        Spliterator<Integer> s = d.spliterator();
        s.estimateSize();
        List<Object> seen = new ArrayList<>();
        for (int i = 0; i < taken; i++) {
            s.tryAdvance(seen::add);
        }
        change.accept(d);
        System.out.println(label + " after " + taken + ": " + run(seen, () -> s.forEachRemaining(seen::add)));
    }

    static TreeMap<Integer, Integer> map() {
        TreeMap<Integer, Integer> m = new TreeMap<>();
        for (int i = 1; i <= 4; i++) {
            m.put(i, i * 10);
        }
        return m;
    }

    /** A change between making a stream or spliterator and reading it. */
    static void view(String label, Function<TreeMap<Integer, Integer>, Collection<?>> view) {
        TreeMap<Integer, Integer> a = map();
        Stream<?> stream = view.apply(a).stream();
        a.put(0, 0);
        String streamed = run(stream::toList);

        TreeMap<Integer, Integer> b = map();
        Stream<?> counted = view.apply(b).stream();
        b.put(0, 0);
        String count = run(counted::count);

        TreeMap<Integer, Integer> c = map();
        Spliterator<?> spliterator = view.apply(c).spliterator();
        c.put(0, 0);
        List<Object> seen = new ArrayList<>();
        String split = run(seen, () -> spliterator.forEachRemaining(seen::add));

        TreeMap<Integer, Integer> d = map();
        Stream<?> parallel = view.apply(d).parallelStream();
        d.put(0, 0);

        TreeMap<Integer, Integer> e = map();
        List<Object> stopped = new ArrayList<>();
        Collection<?> collection = view.apply(e);
        String shortCircuit = run(stopped, () -> collection.stream().anyMatch(x -> {
            stopped.add(x);
            e.put(100, 1);
            return false;
        }));

        System.out.println(label + ": " + streamed + " | " + count + " | " + split + " | " + run(parallel::toList)
                + " | " + shortCircuit);
    }

    public static void main(String[] args) {
        linked("LinkedList add", c -> c.add(9));
        linked("LinkedList removeFirst", c -> c.removeFirst());
        linked("LinkedList removeLast", c -> c.removeLast());
        linked("LinkedList clear", c -> c.clear());
        linked("LinkedList addFirst", c -> c.addFirst(0));

        for (int taken = 0; taken <= 2; taken++) {
            // A full deque grows on the add.
            deque("ArrayDeque full add", 4, taken, d -> d.add(9));
            deque("ArrayDeque pollLast", 16, taken, d -> d.pollLast());
            deque("ArrayDeque clear", 16, taken, d -> d.clear());
        }

        view("keySet", m -> m.keySet());
        view("values", m -> m.values());
        view("entrySet", m -> m.entrySet());
        view("descendingKeySet", m -> m.descendingKeySet());
        view("subMap keySet", m -> m.subMap(0, true, 200, true).keySet());
        view("subMap navigableKeySet", m -> m.subMap(0, true, 200, true).navigableKeySet());
        view("subMap values", m -> m.subMap(0, true, 200, true).values());
        view("subMap entrySet", m -> m.subMap(0, true, 200, true).entrySet());
        view("subMap sequencedKeySet", m -> m.subMap(0, true, 200, true).sequencedKeySet());
        view("headMap keySet", m -> m.headMap(200).keySet());
        view("tailMap values", m -> m.tailMap(0).values());
        view("reversed subMap keySet", m -> m.subMap(0, true, 200, true).descendingMap().keySet());
        view("descending headMap keySet", m -> m.descendingMap().headMap(-1).keySet());
        view("twice reversed keySet", m -> m.descendingMap().descendingMap().keySet());
        view("subSet of keys", m -> new TreeSet<>(m.keySet()).subSet(0, true, 200, true));

        TreeSet<Integer> set = fill(new TreeSet<>(), 4);
        Stream<Integer> sub = set.subSet(0, true, 200, true).stream();
        set.add(5);
        System.out.println("TreeSet.subSet " + run(sub::toList));
        Stream<Integer> head = set.headSet(200).stream();
        set.add(6);
        System.out.println("TreeSet.headSet " + run(head::toList));
        Stream<Integer> descending = set.descendingSet().stream();
        set.add(7);
        System.out.println("TreeSet.descendingSet " + run(descending::toList));
        Stream<Integer> whole = set.stream();
        set.add(8);
        System.out.println("TreeSet " + run(whole::toList));
    }
}
