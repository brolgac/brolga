import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedList;
import java.util.PriorityQueue;
import java.util.Queue;

/**
 * The queues and deques of {@code java.util} in a program that uses no blocking queue: it links
 * none of the blocking queue classes.
 */
public class QueuesWithoutBlocking {
    public static void main(String[] args) {
        Deque<String> deque = new ArrayDeque<>();
        deque.addFirst("b");
        deque.addLast("c");
        deque.push("a");
        Queue<String> linked = new LinkedList<>(deque);
        linked.offer("d");
        linked.removeIf(e -> e.equals("b"));
        Queue<String> sorted = new PriorityQueue<>(linked);
        System.out.println(deque + " " + deque.reversed() + " " + linked + " " + linked.peek() + " " + sorted.poll()
                + " " + deque.pollLast() + " " + deque.contains("a"));
    }
}
