import java.util.Date;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * The edges of the lock classes: time values that overflow a long when scaled, the case of
 * "Not owner" for a condition of another lock, constructors given null, and sub-millisecond
 * sleeps. A sleep prints only whether it lasted at least as long as it asked for.
 */
public class LocksBoundaries {
    interface Step {
        Object run() throws Exception;
    }

    static void show(String label, Step step) {
        try {
            System.out.println(label + ": " + step.run());
        } catch (Exception e) {
            boolean implicit = e instanceof NullPointerException && (e.getMessage() == null || e.getMessage().startsWith("Cannot "));
            System.out.println(label + ": " + e.getClass().getName() + (implicit ? "" : ": " + e.getMessage()));
        }
    }

    static class ReadSub extends ReentrantReadWriteLock.ReadLock {
        ReadSub(ReentrantReadWriteLock lock) {
            super(lock);
        }
    }

    static class WriteSub extends ReentrantReadWriteLock.WriteLock {
        WriteSub(ReentrantReadWriteLock lock) {
            super(lock);
        }
    }

    static final Condition CUSTOM = new Condition() {
        public void await() {}
        public void awaitUninterruptibly() {}
        public long awaitNanos(long nanosTimeout) { return 0; }
        public boolean await(long time, TimeUnit unit) { return false; }
        public boolean awaitUntil(Date deadline) { return false; }
        public void signal() {}
        public void signalAll() {}
    };

    public static void main(String[] args) throws Exception {
        ReentrantLock lock = new ReentrantLock();
        Condition c = lock.newCondition();
        lock.lock();
        lock.lock();

        show("awaitUntil 1653", () -> c.awaitUntil(new Date(-10_000_000_000_000L)));
        show("awaitUntil epoch", () -> c.awaitUntil(new Date(0)));
        show("awaitUntil MIN", () -> c.awaitUntil(new Date(Long.MIN_VALUE)));
        show("awaitUntil now", () -> c.awaitUntil(new Date()));
        show("awaitNanos MIN", () -> c.awaitNanos(Long.MIN_VALUE) == Long.MIN_VALUE);
        for (long nanos : new long[] {Long.MIN_VALUE + 1, Long.MIN_VALUE / 2, -5_000_000_000L, -1_000_000_000L}) {
            show("awaitNanos " + nanos + " is MIN", () -> c.awaitNanos(nanos) == Long.MIN_VALUE);
        }
        show("awaitNanos -1 times out", () -> c.awaitNanos(-1) <= 0);
        show("awaitNanos 0 is non-positive and not MIN", () -> {
            long left = c.awaitNanos(0);
            return left <= 0 && left != Long.MIN_VALUE;
        });
        for (long time : new long[] {Long.MIN_VALUE, -1, 0}) {
            show("await " + time, () -> c.await(time, TimeUnit.NANOSECONDS));
        }
        show("await MIN days", () -> c.await(Long.MIN_VALUE, TimeUnit.DAYS));
        System.out.println("holds after timed waits: " + lock.getHoldCount());

        ReentrantLock otherLock = new ReentrantLock();
        ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
        ReentrantReadWriteLock otherRw = new ReentrantReadWriteLock();
        Condition otherLockCondition = otherLock.newCondition();
        Condition rwCondition = rw.writeLock().newCondition();
        Condition otherRwCondition = otherRw.writeLock().newCondition();
        show("lock.hasWaiters(other lock)", () -> lock.hasWaiters(otherLockCondition));
        show("lock.hasWaiters(read-write)", () -> lock.hasWaiters(rwCondition));
        show("lock.hasWaiters(custom)", () -> lock.hasWaiters(CUSTOM));
        show("lock.hasWaiters(null)", () -> lock.hasWaiters(null));
        show("lock.getWaitQueueLength(other lock)", () -> lock.getWaitQueueLength(otherLockCondition));
        show("lock.getWaitQueueLength(read-write)", () -> lock.getWaitQueueLength(rwCondition));
        show("lock.getWaitQueueLength(custom)", () -> lock.getWaitQueueLength(CUSTOM));
        show("rw.hasWaiters(other read-write)", () -> rw.hasWaiters(otherRwCondition));
        show("rw.hasWaiters(lock)", () -> rw.hasWaiters(c));
        show("rw.hasWaiters(custom)", () -> rw.hasWaiters(CUSTOM));
        show("rw.hasWaiters(null)", () -> rw.hasWaiters(null));
        show("rw.getWaitQueueLength(other read-write)", () -> rw.getWaitQueueLength(otherRwCondition));
        show("rw.getWaitQueueLength(lock)", () -> rw.getWaitQueueLength(c));
        show("rw.getWaitQueueLength(custom)", () -> rw.getWaitQueueLength(CUSTOM));
        show("rw.hasWaiters(own, not held)", () -> rw.hasWaiters(rwCondition));
        show("lock.hasWaiters(own, held)", () -> lock.hasWaiters(c));

        show("ReadLock(null)", () -> new ReadSub(null));
        show("WriteLock(null)", () -> new WriteSub(null));
        show("ReadLock(rw)", () -> new ReadSub(rw).tryLock());

        // Timing is checked only from below, which no load can break. That a sub-millisecond
        // sleep asks for its own length is covered by the runtime's unit tests.
        TimeUnit.NANOSECONDS.sleep(1);
        System.out.println("1 ns sleep returns");
        long start = System.nanoTime();
        TimeUnit.NANOSECONDS.sleep(1_500_000);
        System.out.println("1.5 ms sleep takes at least 1.5 ms: " + (System.nanoTime() - start >= 1_500_000L));
        start = System.nanoTime();
        TimeUnit.MICROSECONDS.sleep(2_500);
        System.out.println("2.5 ms sleep takes at least 2.5 ms: " + (System.nanoTime() - start >= 2_500_000L));
    }
}
