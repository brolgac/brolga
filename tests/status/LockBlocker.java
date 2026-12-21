import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;

/** What a thread that waits for a lock names as its blocker. */
public class LockBlocker {
    public static void main(String[] args) throws InterruptedException {
        ReentrantLock lock = new ReentrantLock();
        lock.lock();
        Thread waiter = new Thread(() -> {
            lock.lock();
            lock.unlock();
        });
        waiter.start();
        while (LockSupport.getBlocker(waiter) == null) {
            Thread.sleep(1);
        }
        System.out.println(LockSupport.getBlocker(waiter).getClass().getName());
        lock.unlock();
        waiter.join();
    }
}
