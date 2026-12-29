package java.util.concurrent;

import java.io.Serializable;
import java.util.AbstractQueue;
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.Objects;
import java.util.SortedSet;
import java.util.Spliterator;
import java.util.function.Consumer;
import java.util.function.Predicate;
import brolga.internal.OneThreadWaits;
import brolga.internal.Threads;

/**
 * A blocking queue without a limit that gives its elements in their order.
 * {@link OrderedElements} holds the elements, and says how they stay whole across the code of the
 * program that compares them. Takers wait only while there is no element, first come first, and
 * the thread that adds one hands it over, as {@link BlockingElements} describes.
 */
public class PriorityBlockingQueue<E> extends AbstractQueue<E> implements BlockingQueue<E>, Serializable {
    private final OrderedElements<E> elements;
    private final BlockingElements.Line<E> takers = new BlockingElements.Line<>();

    public PriorityBlockingQueue() {
        this(11, null);
    }

    public PriorityBlockingQueue(int initialCapacity) {
        this(initialCapacity, null);
    }

    public PriorityBlockingQueue(int initialCapacity, Comparator<? super E> comparator) {
        if (initialCapacity < 1) {
            throw new IllegalArgumentException();
        }
        elements = new OrderedElements<>(comparator);
    }

    @SuppressWarnings("unchecked")
    public PriorityBlockingQueue(Collection<? extends E> c) {
        Comparator<? super E> order = null;
        if (c instanceof SortedSet) {
            order = ((SortedSet<E>) c).comparator();
        } else if (c instanceof PriorityBlockingQueue) {
            order = ((PriorityBlockingQueue<E>) c).comparator();
        }
        elements = new OrderedElements<>(order);
        elements.fill(c);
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

    @SuppressWarnings("unused")
    private void insert(E e) {
        if (elements.comparator() == null) {
            // An element that is compared with nothing is refused too when it has no order.
            Comparable<?> comparable = (Comparable<?>) e;
        }
        while (!BlockingElements.handOver(takers, e) && !elements.tryAdd(e)) {
            // A comparison changed the queue, or waited while another thread did.
        }
    }

    @Override
    public E poll() {
        return elements.poll();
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
        E e = elements.poll();
        if (e != null || timed && nanos <= 0) {
            return e;
        }
        if (Threads.cooperative()) {
            BlockingElements.Waiter<E> waiter = new BlockingElements.Waiter<>(Thread.currentThread(), null, true);
            BlockingElements.awaitService(this, takers, waiter, timed, nanos);
            return waiter.item;
        }
        if (!timed) {
            throw OneThreadWaits.deadlock();
        }
        OneThreadWaits.pause(nanos);
        return elements.poll();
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

    @Override
    public boolean contains(Object o) {
        return elements.contains(o);
    }

    public Comparator<? super E> comparator() {
        return elements.comparator();
    }

    @Override
    public String toString() {
        return super.toString();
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
            E e = elements.poll();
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

    @Override
    public Spliterator<E> spliterator() {
        return elements.spliterator();
    }

    @Override
    public void forEach(Consumer<? super E> action) {
        elements.forEach(action);
    }

    @Override
    public boolean removeIf(Predicate<? super E> filter) {
        return elements.removeIf(filter);
    }

    @Override
    public boolean removeAll(Collection<?> c) {
        Objects.requireNonNull(c);
        return elements.removeIf(e -> c.contains(e));
    }

    @Override
    public boolean retainAll(Collection<?> c) {
        Objects.requireNonNull(c);
        return elements.removeIf(e -> !c.contains(e));
    }
}
