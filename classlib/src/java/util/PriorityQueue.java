/*
 *  Copyright 2014 Alexey Andreev.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
/*
 *  Changed by the brolgac project: renamed from TeaVM's TPriorityQueue to java.util.PriorityQueue,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.util.stream.Stream;
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.io.Serializable;

/**
 *
 * @author Alexey Andreev
 * @param <E>
 */
public class PriorityQueue<E> extends AbstractQueue<E> implements Serializable {
    private Object[] data;
    private Comparator<Object> comparator;
    private Comparator<? super E> originalComparator;
    private int size;
    private int version;

    public PriorityQueue() {
        this(1);
    }

    public PriorityQueue(int initialCapacity) {
        this(initialCapacity, null);
    }

    public PriorityQueue(Collection<? extends E> c) {
        if (c instanceof SortedSet) {
            initFromSortedSet((SortedSet<? extends E>) c);
        } else if (c instanceof PriorityQueue) {
            initFromPriorityQueue((PriorityQueue<? extends E>) c);
        } else {
            setComparator(null);
            fillFromCollection(c);
            restoreHeap();
        }
    }

    public PriorityQueue(PriorityQueue<? extends E> c) {
        initFromPriorityQueue(c);
    }

    public PriorityQueue(SortedSet<? extends E> c) {
        initFromSortedSet(c);
    }

    @SuppressWarnings("unchecked")
    private void initFromSortedSet(SortedSet<? extends E> sortedSet) {
        setComparator((Comparator<? super E>) sortedSet.comparator());
        fillFromCollection(sortedSet);
    }

    @SuppressWarnings("unchecked")
    private void initFromPriorityQueue(PriorityQueue<? extends E> prirityQueue) {
        data = Arrays.copyOf(prirityQueue.data, Math.max(prirityQueue.size, 1));
        size = prirityQueue.size;
        setComparator((Comparator<? super E>) prirityQueue.comparator());
    }

    // Copies the elements in the collection's order. The caller restores the heap if needed.
    private void fillFromCollection(Collection<? extends E> c) {
        Object[] elements = c.toArray();
        for (Object e : elements) {
            Objects.requireNonNull(e);
        }
        data = elements.length == 0 ? new Object[1] : Arrays.copyOf(elements, elements.length, Object[].class);
        size = elements.length;
    }

    public PriorityQueue(Comparator<? super E> comparator) {
        this(16, comparator);
    }

    public PriorityQueue(int initialCapacity, Comparator<? super E> comparator) {
        if (initialCapacity < 1) {
            throw new IllegalArgumentException();
        }
        data = new Object[initialCapacity];
        setComparator(comparator);
    }

    @SuppressWarnings("unchecked")
    private void setComparator(Comparator<? super E> comparator) {
        this.originalComparator = comparator;
        if (comparator == null) {
            comparator = NaturalOrder.instance();
        }
        this.comparator = (Comparator<Object>) comparator;
    }

    public Comparator<? super E> comparator() {
        return originalComparator;
    }

    @Override
    @SuppressWarnings({"unchecked", "unused"})
    public boolean offer(E e) {
        if (e == null) {
            throw new NullPointerException();
        }
        if (originalComparator == null) {
            // Natural order rejects an element that is not Comparable, even in an empty queue.
            Comparable<? super E> comparable = (Comparable<? super E>) e;
        }
        ++version;
        ensureCapacity(size + 1);
        moveUp(size, e);
        ++size;
        return true;
    }

    // Moves item up from index until its parent is not greater, and stores it there.
    private int moveUp(int current, Object item) {
        while (current > 0) {
            int parent = (current - 1) / 2;
            if (comparator.compare(item, data[parent]) < 0) {
                data[current] = data[parent];
                current = parent;
            } else {
                break;
            }
        }
        data[current] = item;
        return current;
    }

    // Moves item down from index past smaller children, preferring the left child on ties.
    private int moveDown(int index, Object item) {
        // Only an index below size / 2 has a child, and for it index * 2 + 1 cannot overflow.
        while (index < size >>> 1) {
            int left = index * 2 + 1;
            int right = left + 1;
            int next;
            if (right >= size || comparator.compare(data[left], data[right]) <= 0) {
                next = left;
            } else {
                next = right;
            }
            if (comparator.compare(item, data[next]) <= 0) {
                break;
            }
            data[index] = data[next];
            index = next;
        }
        data[index] = item;
        return index;
    }

    // Rebuilds the heap property over data[0, size), bottom-up.
    private void restoreHeap() {
        for (int i = size / 2 - 1; i >= 0; i--) {
            moveDown(i, data[i]);
        }
    }

    @Override
    public E poll() {
        if (size == 0) {
            return null;
        }
        @SuppressWarnings("unchecked")
        E elem = (E) data[0];
        removeAt(0);
        return elem;
    }

    @SuppressWarnings("unchecked")
    @Override
    public E peek() {
        if (size == 0) {
            return null;
        }
        return (E) data[0];
    }

    @Override
    public int size() {
        return size;
    }

    @Override
    public Iterator<E> iterator() {
        return walk();
    }

    private Iterator<E> walk() {
        return new Iterator<E>() {
            private int index;
            private int knownVersion = version;
            private int removeIndex = -1;

            // Elements that a removal moved from beyond the cursor to before it.
            private ArrayDeque<E> skipped;
            private E removeSkipped;

            @Override public boolean hasNext() {
                return index < size || skipped != null && !skipped.isEmpty();
            }
            @SuppressWarnings("unchecked")@Override public E next() {
                if (version != knownVersion) {
                    throw new ConcurrentModificationException();
                }
                if (index < size) {
                    removeIndex = index;
                    return (E) data[index++];
                }
                if (skipped != null) {
                    removeIndex = -1;
                    removeSkipped = skipped.poll();
                    if (removeSkipped != null) {
                        return removeSkipped;
                    }
                }
                throw new NoSuchElementException();
            }
            @SuppressWarnings("unchecked")@Override public void remove() {
                if (version != knownVersion) {
                    throw new ConcurrentModificationException();
                }
                if (removeIndex >= 0) {
                    Object moved = removeAt(removeIndex);
                    removeIndex = -1;
                    if (moved == null) {
                        --index;
                    } else {
                        if (skipped == null) {
                            skipped = new ArrayDeque<>();
                        }
                        skipped.add((E) moved);
                    }
                } else if (removeSkipped != null) {
                    for (int i = 0; i < size; i++) {
                        if (data[i] == removeSkipped) {
                            removeAt(i);
                            break;
                        }
                    }
                    removeSkipped = null;
                } else {
                    throw new IllegalStateException();
                }
                knownVersion = version;
            }
        };
    }

    @Override
    public void clear() {
        for (int i = 0; i < size; ++i) {
            data[i] = null;
        }
        size = 0;
        ++version;
    }

    /**
     * Removes the element at index and refills the hole with the last element. Returns that
     * element when it moved up to before index, where an iterator has already been, and null
     * otherwise.
     */
    private Object removeAt(int index) {
        ++version;
        int last = --size;
        Object item = data[last];
        data[last] = null;
        if (index == last) {
            return null;
        }
        if (moveDown(index, item) == index && moveUp(index, item) != index) {
            return item;
        }
        return null;
    }

    @Override
    public boolean removeIf(Predicate<? super E> filter) {
        Objects.requireNonNull(filter);
        return removeMatching(filter);
    }

    @Override
    public boolean removeAll(Collection<?> c) {
        Objects.requireNonNull(c);
        return removeMatching(c::contains);
    }

    @Override
    public boolean retainAll(Collection<?> c) {
        Objects.requireNonNull(c);
        return removeMatching(e -> !c.contains(e));
    }

    /**
     * Tests every element first, then keeps the survivors in order and rebuilds the heap. It counts
     * as a modification even when nothing matches.
     */
    @SuppressWarnings("unchecked")
    private boolean removeMatching(Predicate<? super E> filter) {
        int knownVersion = ++version;
        int end = size;
        boolean[] matched = new boolean[end];
        boolean any = false;
        for (int i = 0; i < end; i++) {
            if (filter.test((E) data[i])) {
                matched[i] = true;
                any = true;
            }
        }
        if (version != knownVersion) {
            throw new ConcurrentModificationException();
        }
        if (!any) {
            return false;
        }
        int kept = 0;
        for (int i = 0; i < end; i++) {
            if (!matched[i]) {
                data[kept++] = data[i];
            }
        }
        Arrays.fill(data, kept, end, null);
        size = kept;
        restoreHeap();
        return true;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void forEach(Consumer<? super E> action) {
        Objects.requireNonNull(action);
        int knownVersion = version;
        Object[] elements = data;
        int end = size;
        for (int i = 0; i < end; i++) {
            action.accept((E) elements[i]);
        }
        if (version != knownVersion) {
            throw new ConcurrentModificationException();
        }
    }

    private void ensureCapacity(int capacity) {
        if (data.length >= capacity) {
            return;
        }
        capacity = (int) Math.max(capacity, Math.min(data.length * 3L / 2, Integer.MAX_VALUE - 8));
        data = Arrays.copyOf(data, capacity);
    }

    @Override
    public Spliterator<E> spliterator() {
        return new IndexSpliterator<>(new IndexSpliterator.Source<E>() {
            @Override
            public int size() {
                return size;
            }

            @Override
            public int modCount() {
                return version;
            }

            @Override
            @SuppressWarnings("unchecked")
            public E get(int index) {
                return (E) data[index];
            }
        }, __jrtCharacteristics());
    }

    @Override
    public int __jrtCharacteristics() {
        return Spliterator.NONNULL | Spliterator.SIZED | Spliterator.SUBSIZED;
    }

    // brolgac: the stream reads the fields, as spliterator() does.
    @Override
    public Stream<E> __jrtStream() {
        return Stream.__jrtFromCollection(new StreamElements<E>(this) {
            @Override
            public int size() {
                return PriorityQueue.this.size;
            }

            @Override
            public Iterator<E> iterator() {
                return walk();
            }
        });
    }
}
