import java.util.*;

/**
 * Where a change under a stream is noticed other than as the JVM does: sorted sets, priority
 * queues, vectors, deques, and a list spliterator over a removed element.
 */
public class StreamFailFastTiming {
    static void changed(String label, Collection<String> collection, Collection<String> through) {
        through.addAll(Arrays.asList("a", "b", "c"));
        int[] seen = {0};
        String end = "ran through";
        try {
            collection.stream().forEach(element -> {
                if (seen[0]++ == 0) {
                    through.add("z");
                }
            });
        } catch (ConcurrentModificationException e) {
            end = "threw";
        }
        System.out.println(label + " saw " + seen[0] + ", " + end);
    }

    public static void main(String[] args) {
        TreeSet<String> tree = new TreeSet<>();
        changed("TreeSet", tree, tree);
        TreeSet<String> backing = new TreeSet<>();
        changed("descending set", backing.descendingSet(), backing);
        PriorityQueue<String> queue = new PriorityQueue<>();
        changed("PriorityQueue", queue, queue);
        Vector<String> vector = new Vector<>();
        changed("Vector", vector, vector);
        ArrayDeque<String> deque = new ArrayDeque<>();
        changed("ArrayDeque", deque, deque);

        List<String> list = new ArrayList<>(List.of("a", "b", "c"));
        try {
            list.spliterator().forEachRemaining(element -> {
                System.out.println("spliterator " + element);
                if ("a".equals(element)) {
                    list.remove("c");
                }
            });
        } catch (ConcurrentModificationException e) {
            System.out.println("spliterator threw");
        }
    }
}
