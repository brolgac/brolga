package java.util.concurrent;

import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The elements of a {@link PriorityBlockingQueue} or a {@link DelayQueue}: a binary heap, in the
 * order {@code PriorityQueue} keeps the same elements in.
 *
 * <p>A comparison is code of the program. It may change this queue, wait and so let another thread
 * change it, or throw. So a change is made in two steps. The first only compares, and finds the
 * slot where an element belongs. The second moves the elements and calls nothing. If the queue has
 * changed in between, which {@link #changes} tells, the first step starts again. A comparison that
 * throws therefore leaves the queue as it was.
 *
 * <p>A walk goes over a copy of the elements, and a removal that follows it takes out that very
 * element, if it is still there.
 */
final class OrderedElements<E> {
    /**
     * An element that remembers the slot it was last moved to, so that its removal need not look
     * for it. The slot is a hint: {@code fill} and {@code removeIf} do not tell it. No other
     * object equals such an element.
     */
    interface Placed {
        int slot();

        void movedTo(int slot);
    }

    /** The place of an element when the queue changed while it was looked for. */
    private static final int CHANGED = -1;

    private final Comparator<? super E> comparator;
    private Object[] heap = new Object[11];
    private int count;
    /** Goes up with every change. */
    private int changes;

    OrderedElements(Comparator<? super E> comparator) {
        this.comparator = comparator;
    }

    /** Takes the elements of a constructor's collection. */
    void fill(Collection<? extends E> c) {
        Object[] given = c.toArray();
        Object[] elements = new Object[given.length];
        for (int i = 0; i < given.length; i++) {
            elements[i] = Objects.requireNonNull(given[i]);
        }
        order(elements, elements.length);
        heap = elements;
        count = elements.length;
    }

    Comparator<? super E> comparator() {
        return comparator;
    }

    int size() {
        return count;
    }

    @SuppressWarnings("unchecked")
    E first() {
        return count == 0 ? null : (E) heap[0];
    }

    @SuppressWarnings("unchecked")
    private boolean goesBefore(Object a, Object b) {
        int order = comparator == null ? ((Comparable<Object>) a).compareTo(b) : comparator.compare((E) a, (E) b);
        return order < 0;
    }

    /** Where an element for this slot belongs, from there towards the first. */
    private int placeAbove(int slot, Object e) {
        int before = changes;
        Object[] in = heap;
        int place = slot;
        while (place > 0) {
            int parent = (place - 1) / 2;
            boolean higher = goesBefore(e, in[parent]);
            if (changes != before) {
                return CHANGED;
            }
            if (!higher) {
                break;
            }
            place = parent;
        }
        return place;
    }

    /** Where an element for this slot belongs, from there towards the end of the first {@code n}. */
    private int placeBelow(Object[] in, int n, int slot, Object e) {
        int before = changes;
        int place = slot;
        while (place < n / 2) {
            int child = 2 * place + 1;
            if (child + 1 < n) {
                boolean right = goesBefore(in[child + 1], in[child]);
                if (changes != before) {
                    return CHANGED;
                }
                if (right) {
                    child++;
                }
            }
            boolean lower = goesBefore(in[child], e);
            if (changes != before) {
                return CHANGED;
            }
            if (!lower) {
                break;
            }
            place = child;
        }
        return place;
    }

    /** Puts an element in at {@code place}, moving those between it and the free {@code slot} down. */
    private static void raise(Object[] in, int slot, int place, Object e) {
        int free = slot;
        while (free != place) {
            int parent = (free - 1) / 2;
            in[free] = in[parent];
            free = parent;
        }
        in[place] = e;
    }

    /** Puts an element in at {@code place}, moving those between it and the free {@code slot} up. */
    private static void sink(Object[] in, int slot, int place, Object e) {
        Object moving = e;
        int at = place;
        while (true) {
            Object there = in[at];
            in[at] = moving;
            if (at == slot) {
                return;
            }
            moving = there;
            at = (at - 1) / 2;
        }
    }

    /** Tells the elements on the way from a slot up to a higher one where they are. */
    private void tell(int from, int to) {
        int at = from;
        while (true) {
            if (heap[at] instanceof Placed placed) {
                placed.movedTo(at);
            }
            if (at == to) {
                return;
            }
            at = (at - 1) / 2;
        }
    }

    /** Makes a heap of the first {@code n}; false when the queue changed meanwhile. */
    private boolean order(Object[] elements, int n) {
        for (int slot = n / 2 - 1; slot >= 0; slot--) {
            Object e = elements[slot];
            int place = placeBelow(elements, n, slot, e);
            if (place == CHANGED) {
                return false;
            }
            sink(elements, slot, place, e);
        }
        return true;
    }

    /** Adds an element; false, and nothing is done, when the queue changed meanwhile. */
    boolean tryAdd(E e) {
        int slot = count;
        int place = placeAbove(slot, e);
        if (place == CHANGED) {
            return false;
        }
        if (slot == heap.length) {
            if (slot == Integer.MAX_VALUE) {
                throw new OutOfMemoryError();
            }
            heap = Arrays.copyOf(heap, (int) Math.min(Integer.MAX_VALUE, slot * 2L + 2));
        }
        raise(heap, slot, place, e);
        tell(slot, place);
        count++;
        changes++;
        return true;
    }

    /** Takes out the element in a slot; false, and nothing is done, when the queue changed meanwhile. */
    private boolean tryRemove(int slot) {
        int last = count - 1;
        Object e = heap[last];
        if (slot != last) {
            int place = placeBelow(heap, last, slot, e);
            if (place == slot) {
                // The last element may come from a part of the heap that belongs higher.
                place = placeAbove(slot, e);
            }
            if (place == CHANGED) {
                return false;
            }
            if (place < slot) {
                raise(heap, slot, place, e);
                tell(slot, place);
            } else {
                sink(heap, slot, place, e);
                tell(place, slot);
            }
        }
        heap[last] = null;
        count = last;
        changes++;
        return true;
    }

    /** Takes out the first element; false when it is another one now, or the queue changed meanwhile. */
    boolean tryTake(E e) {
        return first() == e && tryRemove(0);
    }

    E poll() {
        while (count > 0) {
            E e = first();
            if (tryTake(e)) {
                return e;
            }
        }
        return null;
    }

    void clear() {
        heap = new Object[11];
        count = 0;
        changes++;
    }

    /** Takes out this very element, not an equal one; false when it has gone. */
    boolean removeSame(Object e) {
        int slot = 0;
        if (e instanceof Placed placed && placed.slot() < count && heap[placed.slot()] == e) {
            slot = placed.slot();
        }
        while (slot < count) {
            if (heap[slot] != e) {
                slot++;
            } else if (tryRemove(slot)) {
                return true;
            } else {
                slot = 0;
            }
        }
        return false;
    }

    /** Takes out an equal element; one that went while it was compared is passed over. */
    boolean remove(Object o) {
        if (o instanceof Placed) {
            return removeSame(o);
        }
        if (o != null) {
            for (Object e : toArray()) {
                if (o.equals(e) && removeSame(e)) {
                    return true;
                }
            }
        }
        return false;
    }

    boolean contains(Object o) {
        if (o != null) {
            for (Object e : toArray()) {
                if (o.equals(e)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Removes the elements the predicate accepts, once it has seen every element: one that throws
     * removes nothing.
     */
    @SuppressWarnings("unchecked")
    boolean removeIf(Predicate<? super E> filter) {
        Objects.requireNonNull(filter);
        int before = changes;
        Object[] kept = toArray();
        Object[] chosen = new Object[kept.length];
        int keep = 0;
        int n = 0;
        for (int i = 0; i < kept.length; i++) {
            Object e = kept[i];
            if (filter.test((E) e)) {
                chosen[n++] = e;
            } else {
                kept[keep++] = e;
            }
        }
        if (n == 0) {
            return false;
        }
        Arrays.fill(kept, keep, kept.length, null);
        if (changes == before && order(kept, keep)) {
            heap = kept;
            count = keep;
            changes++;
            return true;
        }
        boolean removed = false;
        for (int i = 0; i < n; i++) {
            removed |= removeSame(chosen[i]);
        }
        return removed;
    }

    @SuppressWarnings("unchecked")
    void forEach(Consumer<? super E> action) {
        Objects.requireNonNull(action);
        for (Object e : toArray()) {
            action.accept((E) e);
        }
    }

    Object[] toArray() {
        return Arrays.copyOf(heap, count);
    }

    <T> T[] toArray(T[] a) {
        int size = count;
        T[] result = a.length >= size ? a : Arrays.copyOf(a, size);
        System.arraycopy(heap, 0, result, 0, size);
        if (result.length > size) {
            result[size] = null;
        }
        return result;
    }

    Iterator<E> iterator() {
        return new Walk();
    }

    Spliterator<E> spliterator() {
        return new Split<>(this);
    }

    /** Gives the elements there were when it was made. */
    private final class Walk implements Iterator<E> {
        private final Object[] elements = toArray();
        private int next;
        private Object given;

        @Override
        public boolean hasNext() {
            return next < elements.length;
        }

        @Override
        @SuppressWarnings("unchecked")
        public E next() {
            if (next == elements.length) {
                throw new NoSuchElementException();
            }
            given = elements[next++];
            return (E) given;
        }

        @Override
        public void remove() {
            if (given == null) {
                throw new IllegalStateException();
            }
            Object e = given;
            given = null;
            removeSame(e);
        }
    }

    /** Goes over the elements there are at its first use. */
    private static final class Split<E> implements Spliterator<E> {
        private static final int CHARACTERISTICS = NONNULL | SIZED | SUBSIZED;

        private OrderedElements<E> source;
        private Spliterator<E> bound;

        Split(OrderedElements<E> source) {
            this.source = source;
        }

        private Spliterator<E> bound() {
            if (bound == null) {
                bound = Spliterators.spliterator(source.toArray(), CHARACTERISTICS);
                source = null;
            }
            return bound;
        }

        @Override
        public boolean tryAdvance(Consumer<? super E> action) {
            Objects.requireNonNull(action);
            return bound().tryAdvance(action);
        }

        @Override
        public void forEachRemaining(Consumer<? super E> action) {
            Objects.requireNonNull(action);
            bound().forEachRemaining(action);
        }

        @Override
        public Spliterator<E> trySplit() {
            return bound().trySplit();
        }

        @Override
        public long estimateSize() {
            return bound().estimateSize();
        }

        @Override
        public int characteristics() {
            return CHARACTERISTICS;
        }
    }
}
