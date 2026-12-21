import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Each call here waits for good on the JVM, because no other thread can end it. These locks do
 * not wait for another thread and throw an Error that names the call, so no JVM output matches.
 */
public class LocksWouldWait {
    interface Step {
        void run() throws Exception;
    }

    static void show(String label, Step step) {
        try {
            step.run();
            System.out.println(label + ": returned");
        } catch (Throwable e) {
            System.out.println(label + ": " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        ReentrantLock lock = new ReentrantLock();
        Condition condition = lock.newCondition();
        lock.lock();
        show("await", condition::await);
        show("awaitUninterruptibly", condition::awaitUninterruptibly);
        lock.unlock();

        ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
        rw.readLock().lock();
        show("write lock while reading", () -> rw.writeLock().lock());
        show("write lockInterruptibly while reading", () -> rw.writeLock().lockInterruptibly());
        show("write tryLock timed while reading", () -> System.out.println(rw.writeLock().tryLock(1, TimeUnit.MILLISECONDS)));
        rw.readLock().unlock();
    }
}
