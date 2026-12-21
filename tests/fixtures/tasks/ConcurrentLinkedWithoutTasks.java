import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * A concurrent linked queue and deque in a program that starts no thread: nothing in them waits
 * or asks which thread runs, so the program links none of the scheduler.
 */
public class ConcurrentLinkedWithoutTasks {
    static int steps;

    /** Counts a step of a walk, which fails once it has taken more than any here needs. */
    static void step() {
        if (++steps > 100) {
            throw new AssertionError("a walk took more than 100 steps");
        }
    }

    public static void main(String[] args) {
        Queue<String> queue = new ConcurrentLinkedQueue<>(List.of("b", "a", "c"));
        queue.offer("d");
        queue.removeIf(e -> {
            step();
            if (e.length() == 1) {
                queue.add(e + "!");
            }
            return e.length() == 1;
        });
        for (String e : queue) {
            step();
            if (e.startsWith("a")) {
                queue.remove(e);
            }
        }
        System.out.println(queue + " " + queue.poll() + " " + queue.size() + " " + queue.stream().count());

        Deque<String> deque = new ConcurrentLinkedDeque<>(queue);
        deque.addFirst("first");
        deque.reversed().addFirst("last");
        Iterator<String> it = deque.descendingIterator();
        it.next();
        deque.forEach(e -> {
            step();
            deque.removeLastOccurrence("c!");
        });
        it.remove();
        System.out.println(deque + " " + deque.reversed() + " " + deque.pollLast() + " " + it.hasNext());
    }
}
