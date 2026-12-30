import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.DelayQueue;
import java.util.concurrent.Delayed;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.LinkedTransferQueue;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A queue holds no element that was taken out of it, for each queue and each way out. */
public class QueueReleases {
    static final int SIZE = 7;

    record Item(int number) implements Delayed {
        @Override
        public long getDelay(TimeUnit unit) {
            return 0;
        }
        @Override
        public int compareTo(Delayed other) {
            return Integer.compare(number, ((Item) other).number);
        }
    }

    record Way(String name, Consumer<Queue<Item>> out) {}

    /** Fills a queue and takes some out. A separate method, so that no local keeps an element. */
    static List<WeakReference<Item>> use(Queue<Item> queue, Way way) {
        var all = new ArrayList<WeakReference<Item>>();
        // Two out and two more in: a ring then wraps around.
        for (int i = 0; i < SIZE + 2; i++) {
            var item = new Item(i);
            all.add(new WeakReference<>(item));
            if (i >= SIZE) {
                queue.remove();
            }
            queue.add(item);
        }
        way.out.accept(queue);
        return all;
    }

    static void test(String name, Supplier<Queue<Item>> maker, Way way) throws InterruptedException {
        Queue<Item> queue = maker.get();
        var all = use(queue, way);
        int kept = -1;
        for (int round = 0; round < 50 && kept != queue.size(); round++) {
            System.gc();
            Thread.sleep(1);
            kept = 0;
            for (var reference : all) {
                if (!reference.refersTo(null)) {
                    kept++;
                }
            }
        }
        System.out.println(name + " " + way.name + ": " + queue.size() + " in the queue, " + kept + " kept");
    }

    static void drop(Collection<Item> from, int number) {
        for (var each = from.iterator(); each.hasNext();) {
            if (each.next().number == number) {
                each.remove();
            }
        }
    }

    public static void main(String[] args) throws InterruptedException {
        var makers = new ArrayList<Supplier<Queue<Item>>>(List.of(
                () -> new ArrayBlockingQueue<>(SIZE), LinkedBlockingQueue::new, LinkedBlockingDeque::new,
                PriorityBlockingQueue::new, DelayQueue::new, LinkedTransferQueue::new,
                ConcurrentLinkedQueue::new, ConcurrentLinkedDeque::new, ArrayDeque::new, PriorityQueue::new,
                LinkedList::new));
        var ways = List.of(
                new Way("remove", Queue::remove),
                new Way("remove all", queue -> {
                    while (!queue.isEmpty()) {
                        queue.remove();
                    }
                }),
                new Way("remove near the front", queue -> queue.remove(new Item(3))),
                new Way("remove near the end", queue -> queue.remove(new Item(7))),
                new Way("remove the end", queue -> queue.remove(new Item(8))),
                new Way("iterator", queue -> drop(queue, 5)),
                new Way("removeIf", queue -> queue.removeIf(item -> item.number % 2 == 0)),
                new Way("clear", Queue::clear),
                new Way("last", queue -> {
                    if (queue instanceof Deque<Item> deque) {
                        deque.removeLast();
                    }
                }),
                new Way("drain two", queue -> {
                    if (queue instanceof BlockingQueue<Item> blocking) {
                        blocking.drainTo(new ArrayList<>(), 2);
                    }
                }));
        for (var maker : makers) {
            String name = maker.get().getClass().getSimpleName();
            for (var way : ways) {
                test(name, maker, way);
            }
        }
    }
}
