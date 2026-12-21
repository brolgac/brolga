import java.util.concurrent.Semaphore;
import java.util.concurrent.locks.LockSupport;

/** What a thread that waits for a permit names as its blocker. */
public class SemaphoreBlocker {
    public static void main(String[] args) throws InterruptedException {
        Semaphore semaphore = new Semaphore(0);
        Thread waiter = new Thread(semaphore::acquireUninterruptibly);
        waiter.start();
        while (LockSupport.getBlocker(waiter) == null) {
            Thread.sleep(1);
        }
        System.out.println(LockSupport.getBlocker(waiter).getClass().getName());
        semaphore.release();
        waiter.join();
    }
}
