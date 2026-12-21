import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;

/**
 * Waits on a latch and a semaphore that nothing can open, for the deadlock report. The JVM waits
 * for good, so only the native side runs. The mode is the first argument:
 * - {@code latch}: a thread counts the latch down once and ends, and main waits for the rest;
 * - {@code semaphore}: main takes the one permit of a fair semaphore, a thread queues for
 *   another, and main asks for one more.
 */
public class LatchDeadlock {
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "latch" -> {
                CountDownLatch latch = new CountDownLatch(2);
                Thread counter = new Thread(latch::countDown, "counter");
                counter.start();
                counter.join();
                latch.await();
            }
            case "semaphore" -> {
                Semaphore permits = new Semaphore(1, true);
                permits.acquire();
                Thread waiter = new Thread(permits::acquireUninterruptibly, "waiter");
                waiter.start();
                while (permits.getQueueLength() == 0) {
                    Thread.yield();
                }
                permits.acquire();
            }
            default -> throw new IllegalArgumentException(args[0]);
        }
    }
}
