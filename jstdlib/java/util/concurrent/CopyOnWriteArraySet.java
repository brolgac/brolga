package java.util.concurrent;

import java.io.Serializable;
import java.util.AbstractSet;
import java.util.Collection;
import java.util.Iterator;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * A set kept in a {@link CopyOnWriteArrayList}, in the order its elements were added. Every method
 * is the list's: {@code add} is its {@code addIfAbsent} and {@code addAll} its
 * {@code addAllAbsent}, so the set is whole wherever the list is. The list is this class's own, so
 * no call here reaches a program's override.
 */
public class CopyOnWriteArraySet<E> extends AbstractSet<E> implements Serializable {
    private static final int SNAPSHOT = Spliterator.IMMUTABLE | Spliterator.DISTINCT;

    private final CopyOnWriteArrayList<E> list = new CopyOnWriteArrayList<>();

    public CopyOnWriteArraySet() {
    }

    /** Another set of this very class has no two equal elements, so nothing is compared. */
    public CopyOnWriteArraySet(Collection<? extends E> c) {
        if (c.getClass() == CopyOnWriteArraySet.class) {
            list.addAll(((CopyOnWriteArraySet<? extends E>) c).list);
        } else {
            list.addAllAbsent(c);
        }
    }

    @Override
    public int size() {
        return list.size();
    }

    @Override
    public boolean isEmpty() {
        return list.isEmpty();
    }

    @Override
    public boolean contains(Object o) {
        return list.contains(o);
    }

    @Override
    public Object[] toArray() {
        return list.toArray();
    }

    @Override
    public <T> T[] toArray(T[] a) {
        return list.toArray(a);
    }

    @Override
    public void clear() {
        list.clear();
    }

    @Override
    public boolean remove(Object o) {
        return list.remove(o);
    }

    @Override
    public boolean add(E e) {
        return list.addIfAbsent(e);
    }

    @Override
    public boolean containsAll(Collection<?> c) {
        return list.containsAll(c);
    }

    @Override
    public boolean addAll(Collection<? extends E> c) {
        return list.addAllAbsent(c) > 0;
    }

    @Override
    public boolean removeAll(Collection<?> c) {
        return list.removeAll(c);
    }

    @Override
    public boolean retainAll(Collection<?> c) {
        return list.retainAll(c);
    }

    @Override
    public Iterator<E> iterator() {
        return list.iterator();
    }

    /**
     * Whether the other object is a set whose iterator gives as many elements as this set has, each
     * equal to one of this set's that no earlier one took. This set is read once, before the other.
     */
    @Override
    public boolean equals(Object o) {
        if (o == this) {
            return true;
        }
        if (!(o instanceof Set<?> other)) {
            return false;
        }
        Object[] mine = list.elements();
        boolean[] taken = new boolean[mine.length];
        int count = 0;
        for (Object theirs : other) {
            int i = 0;
            while (i < mine.length && (taken[i] || !Objects.equals(theirs, mine[i]))) {
                i++;
            }
            if (i == mine.length) {
                return false;
            }
            taken[i] = true;
            count++;
        }
        return count == mine.length;
    }

    @Override
    public boolean removeIf(Predicate<? super E> filter) {
        return list.removeIf(filter);
    }

    @Override
    public void forEach(Consumer<? super E> action) {
        list.forEach(action);
    }

    @Override
    public Spliterator<E> spliterator() {
        return Spliterators.spliterator(list.elements(), SNAPSHOT);
    }

    /** The stream reads the list's array now, as the spliterator does. */
    @Override
    @SuppressWarnings("unchecked")
    public Stream<E> __jrtStream() {
        Object[] a = list.elements();
        return Stream.__jrtFromArray((E[]) a, 0, a.length, SNAPSHOT | Spliterator.SUBSIZED);
    }
}
