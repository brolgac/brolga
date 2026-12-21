package java.util.concurrent;

import java.io.Serializable;
import java.util.AbstractQueue;
import java.util.Collection;
import java.util.Queue;
import java.util.Iterator;
import java.util.Spliterator;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * A first-in, first-out queue without a bound, whose iterators follow it and never throw
 * {@code ConcurrentModificationException}. {@link LinkedElements} holds the elements and says
 * how the queue stays whole across the code it calls. No method here calls another method of
 * this class, so a program's override runs only when the program calls it.
 */
public class ConcurrentLinkedQueue<E> extends AbstractQueue<E> implements Queue<E>, Serializable {
    private final LinkedElements<E> elements = new LinkedElements<>();

    public ConcurrentLinkedQueue() {
    }

    /** No collection is this one yet, so the list stands in as the one that may not be added. */
    public ConcurrentLinkedQueue(Collection<? extends E> c) {
        elements.addAll(elements, c);
    }

    @Override
    public boolean add(E e) {
        elements.addLast(e);
        return true;
    }

    @Override
    public boolean offer(E e) {
        elements.addLast(e);
        return true;
    }

    @Override
    public E poll() {
        return elements.pollFirst();
    }

    @Override
    public E peek() {
        return elements.peekFirst();
    }

    @Override
    public boolean remove(Object o) {
        return o != null && elements.remove(o, true);
    }

    @Override
    public boolean isEmpty() {
        return elements.isEmpty();
    }

    @Override
    public int size() {
        return elements.size();
    }

    @Override
    public boolean contains(Object o) {
        return elements.contains(o);
    }

    /** Appends the collection's elements, all of them or, when it throws or holds a null, none. */
    @Override
    public boolean addAll(Collection<? extends E> c) {
        return elements.addAll(this, c);
    }

    @Override
    public String toString() {
        return elements.describe();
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
        return elements.iterator(true);
    }

    @Override
    public Spliterator<E> spliterator() {
        return elements.spliterator();
    }

    /** What a stream over this collection reports; it reads through the iterator. */
    @Override
    public int __jrtCharacteristics() {
        return LinkedElements.CHARACTERISTICS;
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

    @Override
    public void clear() {
        elements.clear();
    }

    @Override
    public void forEach(Consumer<? super E> action) {
        elements.forEach(action);
    }
}
