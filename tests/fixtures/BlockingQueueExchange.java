import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.SynchronousQueue;

/**
 * A producer thread and a consumer thread pass a million elements through an array queue and
 * through a linked queue, and fewer through the queues where every element is a wait. The
 * consumer checks that each element arrives in its turn and that none is missing. The elements
 * repeat every 128, which is more than any of these queues holds, so an element out of turn
 * cannot pass for the right one; they are the cached small Integers, so an element that needs no
 * wait allocates nothing.
 */
public class BlockingQueueExchange {
    /** Far longer than an exchange takes; a thread still running then has missed a hand-over. */
    static final long JOIN_MILLIS = 100_000;
    static String result;

    static void exchange(String kind, BlockingQueue<Integer> q, int count) throws InterruptedException {
        result = "the consumer did not end";
        Thread producer = new Thread(() -> {
            try {
                for (int i = 0; i < count; i++) {
                    q.put(i & 127);
                }
            } catch (InterruptedException e) {
                result = "the producer was interrupted";
            }
        }, "producer");
        Thread consumer = new Thread(() -> {
            try {
                long sum = 0;
                for (int i = 0; i < count; i++) {
                    int e = q.take();
                    if (e != (i & 127)) {
                        result = "element " + i + " is " + e;
                        return;
                    }
                    sum += e;
                }
                result = "took " + count + " in order, sum " + sum;
            } catch (InterruptedException e) {
                result = "the consumer was interrupted";
            }
        }, "consumer");
        producer.setDaemon(true);
        consumer.setDaemon(true);
        producer.start();
        consumer.start();
        consumer.join(JOIN_MILLIS);
        producer.join(JOIN_MILLIS);
        if (consumer.isAlive() || producer.isAlive()) {
            throw new IllegalStateException(kind + ": the exchange does not end");
        }
        System.out.println(kind + ": " + result + ", left " + q.size());
    }

    public static void main(String[] args) throws InterruptedException {
        exchange("array queue of 64", new ArrayBlockingQueue<>(64), 1_000_000);
        exchange("fair array queue of 1", new ArrayBlockingQueue<>(1, true), 100_000);
        exchange("linked queue of 100", new LinkedBlockingQueue<>(100), 1_000_000);
        exchange("linked deque of 16", new LinkedBlockingDeque<>(16), 250_000);
        exchange("synchronous queue", new SynchronousQueue<>(), 100_000);
    }
}
