import java.util.concurrent.ArrayBlockingQueue;

/**
 * An array queue between two threads, in a program that uses no other blocking queue: it links
 * none of the linked queue, the linked deque and the synchronous queue.
 */
public class BlockingQueueOneKind {
    public static void main(String[] args) throws InterruptedException {
        ArrayBlockingQueue<Integer> q = new ArrayBlockingQueue<>(2);
        Thread producer = Thread.ofVirtual().start(() -> {
            try {
                for (int i = 0; i < 10; i++) {
                    q.put(i);
                }
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        int sum = 0;
        for (int i = 0; i < 10; i++) {
            sum += q.take();
        }
        producer.join();
        System.out.println(sum + " " + q);
    }
}
