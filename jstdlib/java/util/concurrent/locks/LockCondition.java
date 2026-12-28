package java.util.concurrent.locks;

import java.util.ArrayDeque;
import java.util.Date;
import java.util.concurrent.TimeUnit;
import brolga.internal.OneThreadWaits;
import brolga.internal.Threads;
import brolga.internal.WaitQueue;

/**
 * A condition of one lock. In a program whose threads run as tasks, a wait gives up every hold,
 * parks in this condition's first-come queue with the condition as its blocker, and takes the
 * same holds back before it returns or throws. {@code signal} moves the thread that has waited
 * longest into the lock's queue at once, where it keeps its place behind the threads already
 * there and ahead of any that ask later, and is readied when its turn comes.
 *
 * <p>In a program with one thread nobody can be waiting, so {@code signal} has nobody to wake. A
 * wait with a time limit gives up the lock while it sleeps, as on the JVM, so a shutdown hook that
 * a signal starts can take it.
 */
final class LockCondition implements Condition {
    /** What a condition asks of the lock that made it. */
    interface Holder {
        boolean heldByCurrentThread();

        /** Lets go of every hold the running thread has, and returns how many there were. */
        int releaseAll();

        /** Queues {@code thread}, which a signal chose, for the lock, without readying it. */
        WaitQueue.Node transfer(Thread thread);

        /**
         * Takes {@code holds} holds back for the running thread: in the place {@code node} holds
         * in the lock's queue, or, without a signal, as any thread that asks does.
         */
        void reacquire(int holds, WaitQueue.Node node);
    }

    /** A thread waiting on the condition, and its place in the lock's queue once a signal chose it. */
    private static final class Waiter {
        final Thread thread;
        WaitQueue.Node node;

        Waiter(Thread thread) {
            this.thread = thread;
        }
    }

    /** The lock that made this condition. */
    private final Object lock;
    /** The kind of lock, which decides how {@code hasWaiters} words its failure. */
    private final Class<?> kind;
    private final Holder holder;
    /** The waiting threads, longest first; only a cooperative program has any. */
    private ArrayDeque<Waiter> waiters;

    LockCondition(Object lock, Class<?> kind, Holder holder) {
        this.lock = lock;
        this.kind = kind;
        this.holder = holder;
    }

    /**
     * Throws as the owner's {@code hasWaiters} and {@code getWaitQueueLength} do. A condition of
     * another lock of the same kind is "Not owner"; one of another kind, or not from this library,
     * is "not owner".
     */
    static LockCondition checkWaiting(Object lock, Class<?> kind, Condition condition) {
        if (condition == null) {
            throw new NullPointerException();
        }
        if (!(condition instanceof LockCondition other)) {
            throw new IllegalArgumentException("not owner");
        }
        if (other.lock != lock) {
            throw new IllegalArgumentException(other.kind == kind ? "Not owner" : "not owner");
        }
        other.checkHeld();
        return other;
    }

    /** How many threads wait on this condition. */
    int waiting() {
        return waiters == null ? 0 : waiters.size();
    }

    /**
     * Waits for a signal with every hold given up, for at most {@code nanos} if {@code timed}, and
     * takes the holds back. Returns whether a signal came. An interrupt before the signal throws
     * when {@code interruptible}, after the holds are back; any other interrupt is set again.
     */
    private boolean block(boolean interruptible, boolean timed, long nanos) throws InterruptedException {
        Waiter me = new Waiter(Thread.currentThread());
        if (waiters == null) {
            waiters = new ArrayDeque<>();
        }
        waiters.add(me);
        int holds = holder.releaseAll();
        long end = timed ? System.nanoTime() + Math.max(0, nanos) : 0;
        boolean throwing = false;
        boolean interrupted = false;
        // A pool may refuse to stand in for the parking thread by throwing, with the holds given up.
        try {
            while (me.node == null) {
                if (timed) {
                    long left = end - System.nanoTime();
                    if (left <= 0) {
                        break;
                    }
                    LockSupport.parkNanos(this, left);
                } else if (Threads.taskPool()) {
                    WaitQueue.parkForPool(this);
                } else {
                    LockSupport.park(this);
                }
                if (Thread.interrupted()) {
                    if (interruptible && me.node == null) {
                        throwing = true;
                        break;
                    }
                    interrupted = true;
                }
            }
        } finally {
            if (me.node == null) {
                waiters.remove(me);
            }
            holder.reacquire(holds, me.node);
        }
        if (throwing) {
            throw new InterruptedException();
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        return me.node != null;
    }

    private void blockUninterruptibly() {
        try {
            block(false, false, 0);
        } catch (InterruptedException e) {
            throw new AssertionError("an uninterruptible wait does not throw", e);
        }
    }

    private void checkHeld() {
        if (!holder.heldByCurrentThread()) {
            throw new IllegalMonitorStateException();
        }
    }

    /** Sleeps for the time with the lock given up, and takes the same holds back before returning. */
    private void sleepReleased(long nanos) throws InterruptedException {
        int holds = holder.releaseAll();
        try {
            OneThreadWaits.pause(nanos);
        } finally {
            holder.reacquire(holds, null);
        }
    }

    @Override
    public void await() throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        checkHeld();
        if (Threads.cooperative()) {
            block(true, false, 0);
            return;
        }
        throw OneThreadWaits.forever("Condition.await");
    }

    @Override
    public void awaitUninterruptibly() {
        checkHeld();
        if (Threads.cooperative()) {
            blockUninterruptibly();
            return;
        }
        throw OneThreadWaits.forever("Condition.awaitUninterruptibly");
    }

    @Override
    public long awaitNanos(long nanosTimeout) throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        checkHeld();
        long start = System.nanoTime();
        if (Threads.cooperative()) {
            block(true, true, nanosTimeout);
        } else {
            sleepReleased(nanosTimeout);
        }
        long elapsed = Math.max(0, System.nanoTime() - start);
        if (nanosTimeout <= 0) {
            return nanosTimeout >= -elapsed ? -elapsed : Long.MIN_VALUE;
        }
        return nanosTimeout - elapsed;
    }

    @Override
    public boolean await(long time, TimeUnit unit) throws InterruptedException {
        long nanos = unit.toNanos(time);
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        checkHeld();
        if (Threads.cooperative()) {
            return block(true, true, nanos);
        }
        sleepReleased(nanos);
        return false;
    }

    @Override
    public boolean awaitUntil(Date deadline) throws InterruptedException {
        long deadlineMillis = deadline.getTime();
        long now = System.currentTimeMillis();
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        checkHeld();
        long nanos = deadlineMillis > now ? TimeUnit.MILLISECONDS.toNanos(deadlineMillis - now) : 0;
        if (Threads.cooperative()) {
            return block(true, true, nanos);
        }
        sleepReleased(nanos);
        return false;
    }

    @Override
    public void signal() {
        checkHeld();
        if (Threads.cooperative()) {
            if (waiters != null && !waiters.isEmpty()) {
                transfer(waiters.poll());
            }
        }
    }

    @Override
    public void signalAll() {
        checkHeld();
        if (Threads.cooperative()) {
            while (waiters != null && !waiters.isEmpty()) {
                transfer(waiters.poll());
            }
        }
    }

    /**
     * Moves a waiter into the lock's queue, which readies it when it is first and the lock comes
     * free; until then it stays parked here.
     */
    private void transfer(Waiter waiter) {
        waiter.node = holder.transfer(waiter.thread);
    }
}
