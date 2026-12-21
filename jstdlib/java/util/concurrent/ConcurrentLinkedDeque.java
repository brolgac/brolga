package java.util.concurrent;

import java.io.Serializable;
import java.util.AbstractCollection;
import java.util.Collection;
import java.util.Deque;
import java.util.Iterator;
import java.util.Objects;
import java.util.Spliterator;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * A deque without a bound, whose iterators follow it and never throw
 * {@code ConcurrentModificationException}. {@link LinkedElements} holds the elements and says
 * how the deque stays whole across the code it calls. No method here calls another method of
 * this class, so a program's override runs only when the program calls it.
 */
public class ConcurrentLinkedDeque<E> extends AbstractCollection<E> implements Deque<E>, Serializable {
    private final LinkedElements<E> elements = new LinkedElements<>();

    public ConcurrentLinkedDeque() {
    }

    /** No collection is this one yet, so the list stands in as the one that may not be added. */
    public ConcurrentLinkedDeque(Collection<? extends E> c) {
        elements.addAll(elements, c);
    }

    @Override
    public void addFirst(E e) {
        elements.addFirst(e);
    }

    @Override
    public void addLast(E e) {
        elements.addLast(e);
    }

    @Override
    public boolean offerFirst(E e) {
        elements.addFirst(e);
        return true;
    }

    @Override
    public boolean offerLast(E e) {
        elements.addLast(e);
        return true;
    }

    @Override
    public E peekFirst() {
        return elements.peekFirst();
    }

    @Override
    public E peekLast() {
        return elements.peekLast();
    }

    @Override
    public E getFirst() {
        return LinkedElements.present(elements.peekFirst());
    }

    @Override
    public E getLast() {
        return LinkedElements.present(elements.peekLast());
    }

    @Override
    public E pollFirst() {
        return elements.pollFirst();
    }

    @Override
    public E pollLast() {
        return elements.pollLast();
    }

    @Override
    public E removeFirst() {
        return LinkedElements.present(elements.pollFirst());
    }

    @Override
    public E removeLast() {
        return LinkedElements.present(elements.pollLast());
    }

    @Override
    public boolean offer(E e) {
        elements.addLast(e);
        return true;
    }

    @Override
    public boolean add(E e) {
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
    public E remove() {
        return LinkedElements.present(elements.pollFirst());
    }

    @Override
    public E pop() {
        return LinkedElements.present(elements.pollFirst());
    }

    @Override
    public E element() {
        return LinkedElements.present(elements.peekFirst());
    }

    @Override
    public void push(E e) {
        elements.addFirst(e);
    }

    @Override
    public boolean removeFirstOccurrence(Object o) {
        return elements.remove(Objects.requireNonNull(o), true);
    }

    @Override
    public boolean removeLastOccurrence(Object o) {
        return elements.remove(Objects.requireNonNull(o), false);
    }

    @Override
    public boolean remove(Object o) {
        return elements.remove(Objects.requireNonNull(o), true);
    }

    @Override
    public Iterator<E> descendingIterator() {
        return elements.iterator(false);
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
