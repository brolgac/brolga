import java.util.Date;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * A timed wait on a condition gives up the lock while it waits, so a shutdown hook that a signal
 * starts can take it. `MODE` picks the wait. The program prints `ready` once it holds the lock
 * and is about to wait, and the test sends SIGTERM then.
 */
public class LocksSignalled {
    public static void main(String[] args) throws InterruptedException {
        String mode = System.getenv("MODE");
        ReentrantLock lock = new ReentrantLock();
        ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("hook lock free=" + lock.tryLock() + " locked=" + lock.isLocked());
            System.out.println("hook write lock free=" + rw.writeLock().tryLock() + " locked=" + rw.isWriteLocked());
        }));
        lock.lock();
        lock.lock();
        rw.writeLock().lock();
        Condition lockCondition = lock.newCondition();
        Condition writeCondition = rw.writeLock().newCondition();
        System.out.println("ready");
        System.out.flush();
        switch (mode) {
            case "nanos" -> lockCondition.awaitNanos(600_000_000_000L);
            case "time" -> lockCondition.await(600, TimeUnit.SECONDS);
            case "until" -> lockCondition.awaitUntil(new Date(System.currentTimeMillis() + 600_000));
            case "writeNanos" -> writeCondition.awaitNanos(600_000_000_000L);
            case "writeTime" -> writeCondition.await(600, TimeUnit.SECONDS);
            default -> throw new IllegalArgumentException(mode);
        }
        System.out.println("not reached");
    }
}
