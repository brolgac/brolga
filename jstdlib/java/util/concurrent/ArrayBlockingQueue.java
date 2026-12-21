package java.util.concurrent;

import java.io.Serializable;
import java.util.AbstractQueue;
import java.util.Collection;
import java.util.Iterator;
import java.util.Objects;
import java.util.Spliterator;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * A first-in, first-out blocking queue with a fixed capacity. {@link BlockingElements} holds the
 * elements and the waiting threads, and says how the queue stays whole across a wait and across
 * the code it calls. Waiting threads are served first come first whether or not the queue was
 * made fair, which the API allows a queue that is not fair to do.
 *
 * <p>{@code add}, {@code remove()}, {@code element()}, {@code addAll}, {@code isEmpty} and
 * {@code containsAll} call {@code offer}, {@code poll}, {@code peek}, {@code add}, {@code size}
 * and {@code contains} of this object, as {@code AbstractQueue} and {@code AbstractCollection}
 * document, so a program's override of one of those is used there. Each keeps nothing of the
 * queue's across such a call. No other method here calls another method of this class.
 */
public class ArrayBlockingQueue<E> extends AbstractQueue<E> implements BlockingQueue<E>, Serializable {
    private final BlockingElements<E> elements;

    public ArrayBlockingQueue(int capacity) {
        this(capacity, false);
    }

    @SuppressWarnings("this-escape")
    public ArrayBlockingQueue(int capacity, boolean fair) {
        if (capacity <= 0) {
            throw new IllegalArgumentException();
        }
        elements = new BlockingElements<>(this, capacity);
    }

    public ArrayBlockingQueue(int capacity, boolean fair, Collection<? extends E> c) {
        this(capacity, fair);
        elements.fill(c);
    }

    @Override
    public boolean add(E e) {
        if (offer(e)) {
            return true;
        }
        throw new IllegalStateException("Queue full");
    }

    @Override
    public boolean offer(E e) {
        return elements.offer(e, false);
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
    public E poll() {
        return elements.poll(true);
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
    public E peek() {
        return elements.peek(true);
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
    public int size() {
        return elements.size();
    }

    @Override
    public boolean isEmpty() {
        return size() == 0;
    }

    @Override
    public int remainingCapacity() {
        return elements.remainingCapacity();
    }

    @Override
    public boolean remove(Object o) {
        return elements.remove(o, true);
    }

    @Override
    public boolean contains(Object o) {
        return elements.contains(o);
    }

    @Override
    public boolean containsAll(Collection<?> c) {
        for (Object o : c) {
            if (!contains(o)) {
                return false;
            }
        }
        return true;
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
    public Object[] toArray() {
        return elements.toArray();
    }

    @Override
    public <T> T[] toArray(T[] a) {
        return elements.toArray(a);
    }

    @Override
    public String toString() {
        return elements.describe();
    }

    @Override
    public void clear() {
        elements.clear();
    }

    @Override
    public int drainTo(Collection<? super E> c) {
        return elements.drainTo(c, Integer.MAX_VALUE);
    }

    @Override
    public int drainTo(Collection<? super E> c, int maxElements) {
        return elements.drainTo(c, maxElements);
    }

    @Override
    public Iterator<E> iterator() {
        return elements.iterator(true);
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
        return elements.removeAll(c);
    }

    @Override
    public boolean retainAll(Collection<?> c) {
        return elements.retainAll(c);
    }
}
