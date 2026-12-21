import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.SynchronousQueue;

/**
 * Waits on blocking queues that nothing can end, for the deadlock report. The JVM waits for good,
 * so only the native side runs. The mode is the first argument:
 * - {@code take}: a thread puts one element and ends, and main takes two;
 * - {@code put}: a thread waits to add to a full array queue, and main waits behind it;
 * - {@code deque}: a thread waits to take from the last end of an empty deque, and main from the
 *   first;
 * - {@code synchronous}: a thread and main both wait to add to a synchronous queue.
 */
public class BlockingQueueDeadlock {
    static void waiting(Thread thread) {
        for (long turn = 0; thread.getState() != Thread.State.WAITING; turn++) {
            if (turn > 100_000_000L) {
                throw new IllegalStateException(thread.getName() + " does not wait");
            }
            Thread.yield();
        }
    }

    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "take" -> {
                LinkedBlockingQueue<String> q = new LinkedBlockingQueue<>();
                Thread producer = new Thread(() -> q.add("a"), "producer");
                producer.start();
                producer.join();
                q.take();
                q.take();
            }
            case "put" -> {
                ArrayBlockingQueue<String> q = new ArrayBlockingQueue<>(1);
                q.put("a");
                Thread adder = new Thread(() -> {
                    try {
                        q.put("b");
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }, "adder");
                adder.start();
                waiting(adder);
                q.put("c");
            }
            case "deque" -> {
                LinkedBlockingDeque<String> d = new LinkedBlockingDeque<>();
                Thread taker = new Thread(() -> {
                    try {
                        d.takeLast();
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }, "taker");
                taker.start();
                waiting(taker);
                d.takeFirst();
            }
            case "synchronous" -> {
                SynchronousQueue<String> s = new SynchronousQueue<>();
                Thread adder = new Thread(() -> {
                    try {
                        s.put("a");
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }, "adder");
                adder.start();
                waiting(adder);
                s.put("b");
            }
            default -> throw new IllegalArgumentException(args[0]);
        }
    }
}
