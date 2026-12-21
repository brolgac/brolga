import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * A latch and a semaphore in a program that starts no thread: counting down, taking and giving
 * permits and timed waits stay in their one-thread form, so it links none of the scheduler. With
 * the argument {@code latch} or {@code semaphore} it waits for good on one, for the deadlock
 * report.
 */
public class LatchesWithoutTasks {
    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            waitForGood(args[0]);
        }
        CountDownLatch latch = new CountDownLatch(2);
        latch.countDown();
        System.out.println("timed: " + latch.await(2, TimeUnit.MILLISECONDS) + " " + latch.getCount());
        latch.countDown();
        latch.await();
        System.out.println("open: " + latch.getCount());

        Semaphore permits = new Semaphore(2, true);
        permits.acquire(2);
        System.out.println("timed: " + permits.tryAcquire(2, TimeUnit.MILLISECONDS) + " " + permits.getQueueLength());
        permits.release(3);
        permits.acquireUninterruptibly();
        System.out.println("left: " + permits.availablePermits() + " " + permits.drainPermits());
    }

    private static void waitForGood(String what) throws InterruptedException {
        System.out.println("waiting");
        if (what.equals("latch")) {
            new CountDownLatch(1).await();
        } else {
            Semaphore permits = new Semaphore(0);
            permits.acquireUninterruptibly(1);
        }
    }
}
