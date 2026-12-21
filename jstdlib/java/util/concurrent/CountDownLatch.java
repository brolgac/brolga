package java.util.concurrent;

import brolga.internal.OneThreadWaits;
import brolga.internal.Threads;
import brolga.internal.WaitQueue;

/**
 * A count that threads wait to reach zero. In a program whose threads run as tasks, a thread that
 * waits parks in a first-come queue ({@link WaitQueue}) with this latch as its blocker. The count
 * that reaches zero readies the first waiter, and each waiter readies the next as it leaves. Each
 * method reads and writes the count with no call between that can switch threads, so a park never
 * leaves it half changed.
 *
 * <p>In a program with one thread nothing else can count down: an untimed wait for a count above
 * zero ends the program with the deadlock report, and a timed one sleeps for its time.
 */
public class CountDownLatch {
    private int count;
    /** The waiting threads, made by the first one; only a cooperative program has any. */
    private WaitQueue queue;

    public CountDownLatch(int count) {
        if (count < 0) {
            throw new IllegalArgumentException("count < 0");
        }
        this.count = count;
    }

    private boolean open() {
        return count == 0;
    }

    private WaitQueue queue() {
        if (queue == null) {
            queue = new WaitQueue();
        }
        return queue;
    }

    public void await() throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        if (count == 0) {
            return;
        }
        if (Threads.cooperative()) {
            queue().await(true, this::open, this, true, false, 0);
            return;
        }
        throw OneThreadWaits.deadlock();
    }

    public boolean await(long timeout, TimeUnit unit) throws InterruptedException {
        long nanos = unit.toNanos(timeout);
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        if (count == 0) {
            return true;
        }
        if (nanos <= 0) {
            return false;
        }
        if (Threads.cooperative()) {
            return queue().await(true, this::open, this, true, true, nanos);
        }
        OneThreadWaits.pause(nanos);
        return count == 0;
    }

    public void countDown() {
        if (count > 0 && --count == 0) {
            if (Threads.cooperative()) {
                if (queue != null) {
                    queue.wakeFirst();
                }
            }
        }
    }

    public long getCount() {
        return count;
    }

    @Override
    public String toString() {
        return super.toString() + "[Count = " + count + "]";
    }
}
