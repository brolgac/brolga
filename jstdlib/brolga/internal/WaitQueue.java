package brolga.internal;

import java.util.ArrayList;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

/**
 * The threads waiting for one lock, latch or semaphore, first come first served, in a program
 * whose threads run as tasks. A release readies the first waiter, which takes the lock when it
 * runs if it still can; one that finds the lock taken again parks and stays first. A waiter that
 * takes a shared lock readies the next waiter when that one also wants it shared, and one that
 * leaves on a timeout or an interrupt readies whoever is first after it. A condition's
 * {@code signal} queues its waiter here at once ({@link #add}), so the waiter keeps its place
 * while it is still parked.
 *
 * <p>The locks of {@code java.util.concurrent.locks}, {@code CountDownLatch} and
 * {@code Semaphore} share it, so it lives in this package, which all of them can reach.
 */
public final class WaitQueue {
    public static final class Node {
        final Thread thread;
        final boolean shared;
        Node prev;
        Node next;

        Node(Thread thread, boolean shared) {
            this.thread = thread;
            this.shared = shared;
        }
    }

    /** Takes the lock for the first waiter, if it can now. */
    public interface Attempt {
        boolean take();
    }

    private Node head;
    private Node tail;
    private int size;

    public boolean isEmpty() {
        return head == null;
    }

    public int size() {
        return size;
    }

    public boolean contains(Thread thread) {
        for (Node n = head; n != null; n = n.next) {
            if (n.thread == thread) {
                return true;
            }
        }
        return false;
    }

    /** The waiting threads, the last to come first. */
    public ArrayList<Thread> threadsNewestFirst() {
        ArrayList<Thread> threads = new ArrayList<>(size);
        for (Node n = tail; n != null; n = n.prev) {
            threads.add(n.thread);
        }
        return threads;
    }

    /** Whether a waiter wants the lock exclusively. */
    public boolean hasExclusive() {
        for (Node n = head; n != null; n = n.next) {
            if (!n.shared) {
                return true;
            }
        }
        return false;
    }

    /** How many waiters want the lock shared, or exclusively. */
    public int count(boolean shared) {
        int count = 0;
        for (Node n = head; n != null; n = n.next) {
            if (n.shared == shared) {
                count++;
            }
        }
        return count;
    }

    /** How a common-pool worker parks outside {@code CompletableFuture}; null until the pool exists. */
    public static Consumer<Object> poolPark;

    /** Parks untimed, releasing a common-pool worker's slot when the pool exists. */
    public static void parkForPool(Object blocker) {
        if (poolPark != null) {
            poolPark.accept(blocker);
        } else {
            LockSupport.park(blocker);
        }
    }

    /** Readies the first waiter, which tries again when it runs. */
    public void wakeFirst() {
        if (head != null) {
            LockSupport.unpark(head.thread);
        }
    }

    /**
     * Queues the running thread and waits until it is first and {@code attempt} takes the lock.
     * Returns false when {@code nanos} pass first, if {@code timed}. An interrupt throws when
     * {@code interruptible}; otherwise the wait goes on and the interrupt is set again on return.
     */
    public boolean await(boolean shared, Attempt attempt, Object blocker, boolean interruptible, boolean timed,
            long nanos) throws InterruptedException {
        return await(add(Thread.currentThread(), shared), attempt, blocker, interruptible, timed, nanos);
    }

    /** Waits as {@link #await} does, in the place {@code node} holds. */
    private boolean await(Node node, Attempt attempt, Object blocker, boolean interruptible, boolean timed,
            long nanos) throws InterruptedException {
        long end = timed ? System.nanoTime() + Math.max(0, nanos) : 0;
        boolean interrupted = false;
        try {
            while (true) {
                if (head == node && take(node, attempt)) {
                    remove(node);
                    if (node.shared && head != null && head.shared) {
                        wakeFirst();
                    }
                    return true;
                }
                if (timed) {
                    long left = end - System.nanoTime();
                    if (left <= 0) {
                        leave(node);
                        return false;
                    }
                    LockSupport.parkNanos(blocker, left);
                } else {
                    LockSupport.park(blocker);
                }
                if (Thread.interrupted()) {
                    if (interruptible) {
                        leave(node);
                        throw new InterruptedException();
                    }
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Runs the first waiter's attempt; one that throws, at a lock's hold limit, leaves the queue. */
    private boolean take(Node node, Attempt attempt) {
        try {
            return attempt.take();
        } catch (Error e) {
            leave(node);
            throw e;
        }
    }

    /** Waits as {@link #await} does with no time limit and no interrupt, which cannot throw. */
    public void awaitUninterruptibly(boolean shared, Attempt attempt, Object blocker) {
        awaitUninterruptibly(add(Thread.currentThread(), shared), attempt, blocker);
    }

    /** Waits with no time limit and no interrupt in the place {@code node} holds. */
    public void awaitUninterruptibly(Node node, Attempt attempt, Object blocker) {
        try {
            await(node, attempt, blocker, false, false, 0);
        } catch (InterruptedException e) {
            throw new AssertionError("an uninterruptible wait does not throw", e);
        }
    }

    /** Queues {@code thread} last, without readying it. */
    public Node add(Thread thread, boolean shared) {
        Node node = new Node(thread, shared);
        if (tail == null) {
            head = node;
        } else {
            tail.next = node;
            node.prev = tail;
        }
        tail = node;
        size++;
        return node;
    }

    private void remove(Node node) {
        if (node.prev == null) {
            head = node.next;
        } else {
            node.prev.next = node.next;
        }
        if (node.next == null) {
            tail = node.prev;
        } else {
            node.next.prev = node.prev;
        }
        size--;
    }

    /** Leaves without the lock; a first waiter that leaves lets the next one try. */
    private void leave(Node node) {
        boolean first = head == node;
        remove(node);
        if (first) {
            wakeFirst();
        }
    }
}
