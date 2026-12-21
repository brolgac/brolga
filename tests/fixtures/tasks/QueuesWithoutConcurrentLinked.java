import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedList;
import java.util.PriorityQueue;
import java.util.Queue;

/**
 * Queues and deques of other classes, used through the interfaces a concurrent linked queue and
 * deque implement too. The program makes neither of those, so it links none of them.
 */
public class QueuesWithoutConcurrentLinked {
    static String use(Queue<String> queue) {
        queue.offer("b");
        queue.add("a");
        queue.addAll(java.util.List.of("d", "c"));
        queue.removeIf(e -> e.equals("d"));
        Collection<String> elements = queue;
        return queue.peek() + " " + elements.contains("c") + " " + queue.stream().count() + " " + queue.poll()
                + " " + queue.size();
    }

    static String ends(Deque<String> deque) {
        deque.addFirst("y");
        deque.addLast("z");
        deque.reversed().addFirst("end");
        deque.removeLastOccurrence("z");
        StringBuilder sb = new StringBuilder();
        for (var it = deque.descendingIterator(); it.hasNext();) {
            sb.append(it.next());
        }
        return sb + " " + deque.pollFirst() + " " + deque.reversed();
    }

    public static void main(String[] args) {
        System.out.println(use(new ArrayDeque<>()) + ", " + use(new LinkedList<>()) + ", " + use(new PriorityQueue<>()));
        System.out.println(ends(new ArrayDeque<>()) + ", " + ends(new LinkedList<>()));
    }
}
