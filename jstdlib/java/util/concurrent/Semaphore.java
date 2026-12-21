package java.util.concurrent;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import brolga.internal.OneThreadWaits;
import brolga.internal.Threads;
import brolga.internal.WaitQueue;

/**
 * A count of permits. In a program whose threads run as tasks, a thread that cannot take what it
 * asks for parks in a first-come queue ({@link WaitQueue}) with this semaphore as its blocker. A
 * release readies the first waiter, which takes its permits when it runs if there are enough; a
 * first waiter that asks for more than there are keeps the waiters behind it waiting, as the API
 * documents. A fair semaphore lets waiters go first, except to an untimed {@code tryAcquire}; a
 * nonfair one gives permits to whichever thread asks while there are enough.
 *
 * <p>The count may be negative, and a request is granted only when the count less the request is
 * not negative, worked out without overflow. Each method reads and writes the count with no call
 * between that can switch threads, so a park never leaves it half changed. A wait that an
 * interrupt did not end sets the interrupt again through {@code Thread.interrupt}, which a
 * program's subclass can override and make throw; by then the permits are taken.
 *
 * <p>In a program with one thread nothing else can release: an untimed acquire that would wait
 * ends the program with the deadlock report, and a timed one sleeps for its time.
 */
public class Semaphore implements Serializable {
    private final boolean fair;
    private int permits;
    /** The waiting threads, made by the first one; only a cooperative program has any. */
    private WaitQueue queue;

    public Semaphore(int permits) {
        this(permits, false);
    }

    public Semaphore(int permits, boolean fair) {
        this.permits = permits;
        this.fair = fair;
    }

    private static void checkCount(int count) {
        if (count < 0) {
            throw new IllegalArgumentException();
        }
    }

    /** Takes {@code count} permits if that leaves the count at zero or above. */
    private boolean take(int count) {
        if ((long) permits - count < 0) {
            return false;
        }
        permits -= count;
        return true;
    }

    /**
     * Takes {@code count} permits for a thread that is not queued: on a fair semaphore only when
     * nobody waits, unless {@code barge} is set.
     */
    private boolean enter(int count, boolean barge) {
        if (fair && !barge && queue != null && !queue.isEmpty()) {
            return false;
        }
        return take(count);
    }

    private WaitQueue queue() {
        if (queue == null) {
            queue = new WaitQueue();
        }
        return queue;
    }

    private void acquireInterruptibly(int count) throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        if (enter(count, false)) {
            return;
        }
        if (Threads.cooperative()) {
            queue().await(true, () -> take(count), this, true, false, 0);
            return;
        }
        throw OneThreadWaits.deadlock();
    }

    private void acquireAlways(int count) {
        if (enter(count, false)) {
            return;
        }
        if (Threads.cooperative()) {
            queue().awaitUninterruptibly(true, () -> take(count), this);
            return;
        }
        throw OneThreadWaits.deadlock();
    }

    private boolean acquireWithin(int count, long timeout, TimeUnit unit) throws InterruptedException {
        long nanos = unit.toNanos(timeout);
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        if (enter(count, false)) {
            return true;
        }
        if (nanos <= 0) {
            return false;
        }
        if (Threads.cooperative()) {
            return queue().await(true, () -> take(count), this, true, true, nanos);
        }
        OneThreadWaits.pause(nanos);
        return take(count);
    }

    /** Adds {@code count} permits and readies the first waiter. */
    private void give(int count) {
        int next = permits + count;
        if (next < permits) {
            throw new Error("Maximum permit count exceeded");
        }
        permits = next;
        if (Threads.cooperative()) {
            if (queue != null) {
                queue.wakeFirst();
            }
        }
    }

    public void acquire() throws InterruptedException {
        acquireInterruptibly(1);
    }

    public void acquireUninterruptibly() {
        acquireAlways(1);
    }

    public boolean tryAcquire() {
        return enter(1, true);
    }

    public boolean tryAcquire(long timeout, TimeUnit unit) throws InterruptedException {
        return acquireWithin(1, timeout, unit);
    }

    public void release() {
        give(1);
    }

    public void acquire(int permits) throws InterruptedException {
        checkCount(permits);
        acquireInterruptibly(permits);
    }

    public void acquireUninterruptibly(int permits) {
        checkCount(permits);
        acquireAlways(permits);
    }

    public boolean tryAcquire(int permits) {
        checkCount(permits);
        return enter(permits, true);
    }

    public boolean tryAcquire(int permits, long timeout, TimeUnit unit) throws InterruptedException {
        checkCount(permits);
        return acquireWithin(permits, timeout, unit);
    }

    public void release(int permits) {
        checkCount(permits);
        give(permits);
    }

    public int availablePermits() {
        return permits;
    }

    /** Takes every permit there is, or sets a negative count to zero, and returns the count. */
    public int drainPermits() {
        int drained = permits;
        permits = 0;
        return drained;
    }

    protected void reducePermits(int reduction) {
        checkCount(reduction);
        int next = permits - reduction;
        if (next > permits) {
            throw new Error("Permit count underflow");
        }
        permits = next;
    }

    public boolean isFair() {
        return fair;
    }

    public final boolean hasQueuedThreads() {
        return getQueueLength() > 0;
    }

    public final int getQueueLength() {
        if (Threads.cooperative()) {
            return queue == null ? 0 : queue.size();
        }
        return 0;
    }

    /** The waiting threads, the last to come first, as the JVM is seen to list them. */
    protected Collection<Thread> getQueuedThreads() {
        if (Threads.cooperative()) {
            if (queue != null) {
                return queue.threadsNewestFirst();
            }
        }
        return new ArrayList<>();
    }

    @Override
    public String toString() {
        return super.toString() + "[Permits = " + permits + "]";
    }
}
