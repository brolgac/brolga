package java.util.concurrent;

import java.io.Serializable;
import java.util.AbstractQueue;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.Objects;
import java.util.Spliterator;
import java.util.Spliterators;

/**
 * A blocking queue that holds nothing: an add waits for a take and a take for an add. It is a
 * {@link BlockingElements} with no capacity, which hands an element straight from the thread
 * that adds it to the first thread waiting to take, or from the first thread waiting to add to
 * the thread that takes. Waiting threads are served first come first whether or not the queue
 * was made fair, which the API allows a queue that is not fair to do. As a collection it is
 * always empty; {@code drainTo} takes the elements of the threads waiting to add.
 *
 * <p>{@code add}, {@code remove()}, {@code element()} and {@code addAll} call {@code offer},
 * {@code poll}, {@code peek} and {@code add} of this object, as {@code AbstractQueue} documents
 * for a class that inherits them, so a program's override of one of those is used there. No
 * other method here calls another method of this class.
 */
public class SynchronousQueue<E> extends AbstractQueue<E> implements BlockingQueue<E>, Serializable {
    private final BlockingElements<E> elements;

    public SynchronousQueue() {
        this(false);
    }

    @SuppressWarnings("this-escape")
    public SynchronousQueue(boolean fair) {
        elements = new BlockingElements<>(this, 0);
    }

    @Override
    public boolean add(E e) {
        if (offer(e)) {
            return true;
        }
        throw new IllegalStateException("Queue full");
    }

    @Override
    public boolean addAll(Collection<? extends E> c) {
        Objects.requireNonNull(c);
        if (c == this) {
            throw new IllegalArgumentException();
        }
        boolean changed = false;
        for (E e : c) {
            if (add(e)) {
                changed = true;
            }
        }
        return changed;
    }

    @Override
    public void put(E e) throws InterruptedException {
        elements.put(e, false, true);
    }

    @Override
    public boolean offer(E e, long timeout, TimeUnit unit) throws InterruptedException {
        return elements.offerWithin(e, false, timeout, unit);
    }

    @Override
    public boolean offer(E e) {
        return elements.offer(e, false);
    }

    @Override
    public E take() throws InterruptedException {
        return elements.take(true, true);
    }

    @Override
    public E poll(long timeout, TimeUnit unit) throws InterruptedException {
        return elements.pollWithin(true, timeout, unit);
    }

    @Override
    public E poll() {
        return elements.poll(true);
    }

    @Override
    public E remove() {
        return BlockingElements.present(poll());
    }

    @Override
    public E element() {
        return BlockingElements.present(peek());
    }

    @Override
    public boolean isEmpty() {
        return true;
    }

    @Override
    public int size() {
        return 0;
    }

    @Override
    public int remainingCapacity() {
        return 0;
    }

    @Override
    public void clear() {
    }

    @Override
    public boolean contains(Object o) {
        return false;
    }

    @Override
    public boolean remove(Object o) {
        return false;
    }

    @Override
    public boolean containsAll(Collection<?> c) {
        return c.isEmpty();
    }

    @Override
    public boolean removeAll(Collection<?> c) {
        return false;
    }

    @Override
    public boolean retainAll(Collection<?> c) {
        return false;
    }

    @Override
    public E peek() {
        return null;
    }

    @Override
    public Iterator<E> iterator() {
        return Collections.emptyIterator();
    }

    @Override
    public Spliterator<E> spliterator() {
        return Spliterators.emptySpliterator();
    }

    @Override
    public Object[] toArray() {
        return new Object[0];
    }

    @Override
    public <T> T[] toArray(T[] a) {
        if (a.length > 0) {
            a[0] = null;
        }
        return a;
    }

    @Override
    public String toString() {
        return "[]";
    }

    @Override
    public int drainTo(Collection<? super E> c) {
        return elements.drainTo(c, Integer.MAX_VALUE);
    }

    @Override
    public int drainTo(Collection<? super E> c, int maxElements) {
        return elements.drainTo(c, maxElements);
    }
}
