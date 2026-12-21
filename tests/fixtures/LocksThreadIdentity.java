import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * A read hold belongs to a thread itself, whatever the thread's {@code hashCode} and
 * {@code equals} say, and the lock calls neither.
 */
public class LocksThreadIdentity {
    static final ReentrantReadWriteLock LOCK = new ReentrantReadWriteLock();

    /** Has another hash at each call. */
    static final class Restless extends Thread {
        static int calls;

        @Override
        public int hashCode() {
            return ++calls;
        }

        @Override
        public void run() {
            LOCK.readLock().lock();
            LOCK.readLock().lock();
            System.out.println("holds " + LOCK.getReadHoldCount() + " of " + LOCK.getReadLockCount());
            LOCK.readLock().unlock();
            LOCK.readLock().unlock();
            System.out.println("unlocked, hashCode calls " + calls);
        }
    }

    /** Equals every other of its class. */
    static final class Twin extends Thread {
        static int calls;

        Twin(Runnable body) {
            super(body);
        }

        @Override
        public boolean equals(Object other) {
            calls++;
            return other instanceof Twin;
        }

        @Override
        public int hashCode() {
            calls++;
            return 1;
        }
    }

    static void run(Thread thread) throws InterruptedException {
        thread.start();
        thread.join();
    }

    static void unlockWithoutAHold() {
        try {
            LOCK.readLock().unlock();
            System.out.println("unlocked another thread's hold");
        } catch (IllegalMonitorStateException e) {
            System.out.println("no hold to unlock");
        }
    }

    public static void main(String[] args) throws InterruptedException {
        run(new Restless());

        // The first twin ends with its hold, which the second neither sees nor releases.
        run(new Twin(() -> LOCK.readLock().lock()));
        run(new Twin(() -> {
            System.out.println("twin holds " + LOCK.getReadHoldCount() + " of " + LOCK.getReadLockCount());
            unlockWithoutAHold();
            LOCK.readLock().lock();
            System.out.println("twin holds " + LOCK.getReadHoldCount() + " of " + LOCK.getReadLockCount());
            LOCK.readLock().unlock();
            unlockWithoutAHold();
        }));
        System.out.println("held " + LOCK.getReadLockCount() + ", calls " + Twin.calls);

        // Enough holders for the lock's record of them to grow, each keeping one hold of two.
        for (int i = 0; i < 100; i++) {
            run(new Twin(() -> {
                LOCK.readLock().lock();
                LOCK.readLock().lock();
                LOCK.readLock().unlock();
                if (LOCK.getReadHoldCount() != 1) {
                    System.out.println("wrong count " + LOCK.getReadHoldCount());
                }
            }));
        }
        System.out.println("held " + LOCK.getReadLockCount() + ", calls " + Twin.calls);
    }
}
