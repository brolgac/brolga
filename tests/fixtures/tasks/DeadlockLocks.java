import java.util.concurrent.Semaphore;
import java.util.concurrent.locks.AbstractOwnableSynchronizer;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Threads that park for good for something of java.util.concurrent, for the deadlock report. The
 * JVM waits for good, so only the native side runs. The mode is the first argument:
 * - {@code write}: main holds the write lock that a reader and a writer want;
 * - {@code read}: main holds only the read lock that a writer wants, so nobody is the holder;
 * - {@code condition}: a thread waits for a condition nobody signals, and main has its lock;
 * - {@code semaphore}: a thread wants a permit, which has no holder;
 * - {@code own}: a thread parks for the program's own synchronizer, and another for its own lock;
 * - {@code ended}: a thread ended with the lock main wants.
 */
public class DeadlockLocks {
    static final class Gate extends AbstractOwnableSynchronizer {
        void enter() {
            setExclusiveOwnerThread(Thread.currentThread());
        }
    }

    static final class NamedLock extends ReentrantLock {
    }

    public static void main(String[] args) throws Exception {
        ReentrantLock lock = new ReentrantLock();
        ReentrantReadWriteLock both = new ReentrantReadWriteLock();
        switch (args[0]) {
            case "write" -> {
                both.writeLock().lock();
                start("reader", () -> both.readLock().lock());
                start("writer", () -> both.writeLock().lock());
            }
            case "read" -> {
                both.readLock().lock();
                start("writer", () -> both.writeLock().lock());
            }
            case "condition" -> {
                Condition condition = lock.newCondition();
                start("waiter", () -> {
                    lock.lock();
                    condition.awaitUninterruptibly();
                });
                Thread.sleep(20);
                lock.lock();
            }
            case "semaphore" -> start("taker", () -> new Semaphore(0).acquireUninterruptibly());
            case "own" -> {
                Gate gate = new Gate();
                gate.enter();
                NamedLock named = new NamedLock();
                named.lock();
                start("parker", () -> LockSupport.park(gate));
                start("locker", named::lock);
            }
            case "ended" -> {
                Thread brief = start("brief", lock::lock);
                brief.join();
                lock.lock();
            }
            default -> throw new IllegalArgumentException(args[0]);
        }
        LockSupport.park();
    }

    private static Thread start(String name, Runnable body) {
        Thread thread = new Thread(body, name);
        thread.start();
        return thread;
    }
}
