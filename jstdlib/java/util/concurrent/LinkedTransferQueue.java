package java.util.concurrent;

import java.io.Serializable;
import java.util.AbstractQueue;
import java.util.Collection;
import java.util.Iterator;
import java.util.Spliterator;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * A first-in, first-out queue without a limit, whose adders can wait until their element has been
 * received. {@link TransferElements} holds the elements and the waiting threads.
 *
 * <p>{@code add}, {@code remove()}, {@code element()}, {@code addAll} and {@code containsAll} call
 * the methods of this object that {@code AbstractQueue} and {@code AbstractCollection} document. No
 * other method here calls another method of this class.
 */
public class LinkedTransferQueue<E> extends AbstractQueue<E> implements TransferQueue<E>, Serializable {
    private final TransferElements<E> elements;

    @SuppressWarnings("this-escape")
    public LinkedTransferQueue() {
        elements = new TransferElements<>(this);
    }

    public LinkedTransferQueue(Collection<? extends E> c) {
        this();
        elements.fill(c);
    }

    @Override
    public boolean add(E e) {
        return offer(e);
    }

    @Override
    public boolean offer(E e) {
        return elements.offer(e, false);
    }

    @Override
    public void put(E e) {
        elements.offer(e, false);
    }

    @Override
    public boolean offer(E e, long timeout, TimeUnit unit) {
        return elements.offer(e, false);
    }

    @Override
    public boolean tryTransfer(E e) {
        return elements.tryTransfer(e);
    }

    @Override
    public void transfer(E e) throws InterruptedException {
        elements.transfer(e, false, 0);
    }

    @Override
    public boolean tryTransfer(E e, long timeout, TimeUnit unit) throws InterruptedException {
        return elements.transfer(e, true, unit.toNanos(timeout));
    }

    @Override
    public boolean hasWaitingConsumer() {
        return elements.takerWaits();
    }

    @Override
    public int getWaitingConsumerCount() {
        return elements.waitingTakers();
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
        long nanos = unit.toNanos(timeout);
        // By probe, an interrupt that is already set doesn't matter when there is an element.
        E e = elements.poll(true);
        return e != null ? e : elements.pollWithin(true, nanos, TimeUnit.NANOSECONDS);
    }

    @Override
    public E peek() {
        return elements.peek(true);
    }

    @Override
    public int size() {
        return elements.size();
    }

    @Override
    public boolean isEmpty() {
        return elements.size() == 0;
    }

    @Override
    public int remainingCapacity() {
        return Integer.MAX_VALUE;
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
