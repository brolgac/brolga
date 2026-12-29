package java.util.concurrent;

import java.util.AbstractQueue;
import java.util.Collection;
import java.util.Iterator;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;
import brolga.internal.OneThreadWaits;
import brolga.internal.Threads;

/**
 * A blocking queue without a limit that gives an element once its delay has passed.
 * {@link OrderedElements} holds the elements.
 *
 * <p>An element becomes available with time, not through a thread that could hand it over. So the
 * takers wait in a line, and only the first of them watches the queue's head: it parks for the
 * head's delay, and with no limit while there is none. It is readied when an element becomes the
 * head. A taker that leaves the front of the line, for whatever reason, readies the next, which
 * then looks at the head itself. Another thread can take the element before a readied taker runs,
 * and the taker then waits on.
 */
public class DelayQueue<E extends Delayed> extends AbstractQueue<E> implements BlockingQueue<E> {
    private final OrderedElements<E> elements = new OrderedElements<>(null);
    private final BlockingElements.Line<E> takers = new BlockingElements.Line<>();
    /** What {@link #poll} found when it last returned null: the head's delay, or the longest there is. */
    private long untilHead;

    public DelayQueue() {
    }

    @SuppressWarnings("this-escape")
    public DelayQueue(Collection<? extends E> c) {
        addAll(c);
    }

    @Override
    public boolean add(E e) {
        return offer(e);
    }

    @Override
    public boolean offer(E e) {
        insert(Objects.requireNonNull(e));
        return true;
    }

    @Override
    public void put(E e) {
        offer(e);
    }

    @Override
    public boolean offer(E e, long timeout, TimeUnit unit) {
        return offer(e);
    }

    private void insert(E e) {
        while (!elements.tryAdd(e)) {
            // A comparison changed the queue, or waited while another thread did.
        }
        if (elements.first() == e) {
            readyFirst();
        }
    }

    private void readyFirst() {
        if (Threads.cooperative() && takers.first != null) {
            LockSupport.unpark(takers.first.thread);
        }
    }

    @Override
    public E poll() {
        return expired();
    }

    /** Takes the head if its delay has passed. The delay is asked again when the head has changed. */
    private E expired() {
        while (true) {
            E head = elements.first();
            if (head == null) {
                untilHead = Long.MAX_VALUE;
                return null;
            }
            long delay = head.getDelay(TimeUnit.NANOSECONDS);
            if (elements.first() == head) {
                if (delay > 0) {
                    untilHead = delay;
                    return null;
                }
                if (elements.tryTake(head)) {
                    return head;
                }
            }
        }
    }

    @Override
    public E take() throws InterruptedException {
        return take(false, 0);
    }

    @Override
    public E poll(long timeout, TimeUnit unit) throws InterruptedException {
        return take(true, unit.toNanos(timeout));
    }

    private E take(boolean timed, long nanos) throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        long end = timed ? System.nanoTime() + Math.max(0, nanos) : 0;
        BlockingElements.Waiter<E> waiter = null;
        try {
            while (true) {
                E e = expired();
                if (e != null) {
                    return e;
                }
                // Nothing switches threads from here to the park, so untilHead still holds.
                long left = timed ? end - System.nanoTime() : Long.MAX_VALUE;
                if (left <= 0) {
                    return null;
                }
                if (Thread.interrupted()) {
                    throw new InterruptedException();
                }
                if (!Threads.cooperative()) {
                    if (!timed && elements.size() == 0) {
                        throw OneThreadWaits.deadlock();
                    }
                    OneThreadWaits.pause(Math.min(left, untilHead));
                    continue;
                }
                if (waiter == null) {
                    waiter = new BlockingElements.Waiter<>(Thread.currentThread(), null, true);
                    takers.add(waiter);
                }
                if (takers.first == waiter) {
                    left = Math.min(left, untilHead);
                }
                if (left == Long.MAX_VALUE) {
                    BlockingElements.park(this);
                } else {
                    LockSupport.parkNanos(this, left);
                }
            }
        } finally {
            if (waiter != null) {
                boolean watched = takers.first == waiter;
                takers.remove(waiter);
                if (watched) {
                    readyFirst();
                }
            }
        }
    }

    @Override
    public E remove() {
        return super.remove();
    }

    @Override
    public E peek() {
        return elements.first();
    }

    @Override
    public int size() {
        return elements.size();
    }

    @Override
    public int remainingCapacity() {
        return Integer.MAX_VALUE;
    }

    @Override
    public boolean remove(Object o) {
        return elements.remove(o);
    }

    /** Takes out this very element, whatever its {@code equals} says. */
    boolean removeSame(Object e) {
        return elements.removeSame(e);
    }

    @Override
    public int drainTo(Collection<? super E> c) {
        return drainTo(c, Integer.MAX_VALUE, elements.size());
    }

    @Override
    public int drainTo(Collection<? super E> c, int maxElements) {
        return drainTo(c, maxElements, elements.size());
    }

    /** Moves one element after the other; one the collection throws on comes back. */
    private int drainTo(Collection<? super E> c, int max, int there) {
        Objects.requireNonNull(c);
        if (c == this) {
            throw new IllegalArgumentException();
        }
        int moved = 0;
        while (moved < max && moved < there) {
            E e = expired();
            if (e == null) {
                break;
            }
            boolean added = false;
            try {
                c.add(e);
                added = true;
            } finally {
                if (!added) {
                    insert(e);
                }
            }
            moved++;
        }
        return moved;
    }

    @Override
    public void clear() {
        elements.clear();
    }

    @Override
    public Object[] toArray() {
        return elements.toArray();
    }

    @Override
    public <T> T[] toArray(T[] a) {
        return elements.toArray(a);
    }

    @Override
    public Iterator<E> iterator() {
        return elements.iterator();
    }
}
