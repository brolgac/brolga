import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;

// The blocker of a thread that waits for a lock, and of one that waits on a condition.
public class LockBlocker {
    public static void main(String[] args) throws Exception {
        ReentrantLock lock = new ReentrantLock();
        Condition condition = lock.newCondition();
        Thread awaiting = new Thread(() -> {
            lock.lock();
            condition.awaitUninterruptibly();
            lock.unlock();
        });
        awaiting.setDaemon(true);
        show("await", awaiting);
        lock.lock();
        Thread locking = new Thread(lock::lock);
        locking.setDaemon(true);
        show("lock", locking);
    }

    static void show(String label, Thread thread) throws Exception {
        thread.start();
        while (thread.getState() != Thread.State.WAITING) {
            Thread.sleep(1);
        }
        System.out.println(label + " " + LockSupport.getBlocker(thread).getClass().getName());
    }
}
