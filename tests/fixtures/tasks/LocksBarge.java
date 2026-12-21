import java.util.concurrent.locks.ReentrantLock;

/**
 * An untimed tryLock takes a free fair lock while a thread is still queued for it. Here a released
 * waiter runs only once main switches, and nothing between the release and the tryLock switches,
 * so b is still queued and the lock free when main asks. The JVM may run b at once, so it cannot be
 * held in that state, and only the native side runs this.
 */
public class LocksBarge {
    public static void main(String[] args) throws Exception {
        ReentrantLock lock = new ReentrantLock(true);
        lock.lock();
        Thread b = new Thread(() -> {
            lock.lock();
            lock.unlock();
        }, "b");
        b.start();
        while (!lock.hasQueuedThread(b)) {
            Thread.yield();
        }
        lock.unlock();
        boolean queued = lock.hasQueuedThread(b);
        boolean free = !lock.isLocked();
        boolean took = lock.tryLock();
        boolean stillQueued = lock.hasQueuedThread(b);
        System.out.println("b queued " + queued + ", lock free " + free + ", untimed tryLock " + took
                + ", b still queued " + stillQueued);
        lock.unlock();
        b.join();
    }
}
