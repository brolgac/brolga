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
 *  Changed by the brolgac project: renamed from TeaVM's TArrayList to java.util.ArrayList,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.util.Arrays;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.Consumer;
import java.io.Serializable;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

public class ArrayList<E> extends AbstractList<E> implements List<E>, RandomAccess, Cloneable, Serializable {
    private E[] array;
    private int size;

    public ArrayList() {
        this(10);
    }

    @SuppressWarnings("unchecked")
    public ArrayList(int initialCapacity) {
        if (initialCapacity < 0) {
            throw new IllegalArgumentException("Illegal Capacity: " + initialCapacity);
        }
        array = (E[]) new Object[initialCapacity];
    }

    @SuppressWarnings("unchecked")
    public ArrayList(Collection<? extends E> c) {
        // Always a copy, since the elements must end up in an Object[] that no one else holds.
        Object[] elements = c.toArray();
        size = elements.length;
        array = (E[]) new Object[size];
        System.arraycopy(elements, 0, array, 0, size);
    }

    /** Reads the backing array, so an overridden get does not show. */
    @Override
    public Spliterator<E> spliterator() {
        return new IndexSpliterator<>(new IndexSpliterator.Source<E>() {
            @Override
            public int size() {
                return size;
            }

            @Override
            public int modCount() {
                return modCount;
            }

            @Override
            public E get(int index) {
                return array[index];
            }

            @Override
            public int readable() {
                return array.length;
            }
        }, __jrtCharacteristics());
    }

    // brolgac: a class's own stream() lets the compiler call the hook directly where nothing
    // overrides it.
    @Override
    public Stream<E> stream() {
        return __jrtStream();
    }

    /** Walks the backing array, with the JVM's modification checks; no Spliterator on this path. */
    @Override
    public Stream<E> __jrtStream() {
        return Stream.__jrtFromArrayList(this);
    }

    /** The backing array, for the stream source. */
    public Object[] __jrtArray() {
        return array;
    }

    /** The size, for the stream source, whatever a subclass's size() says. */
    public int __jrtSize() {
        return size;
    }

    /** The modification count, for the stream source's checks. */
    public int __jrtModCount() {
        return modCount;
    }

    public void trimToSize() {
        modCount++;
        if (size < array.length) {
            array = copyArray(size);
        }
    }

    // Growing the array on request is a structural change, as the class documentation says.
    public void ensureCapacity(int minCapacity) {
        if (minCapacity > array.length) {
            modCount++;
            reserve(minCapacity);
        }
    }

    // The list's own edits grow it here, past any override of ensureCapacity, as on the JVM.
    private void reserve(int minCapacity) {
        if (array.length < minCapacity) {
            int newLength = array.length < Integer.MAX_VALUE / 2
                    ? Math.max(minCapacity, Math.max(array.length * 2, 5))
                    : Integer.MAX_VALUE;
            array = copyArray(newLength);
        }
    }

    // A new Object[] of the list's elements, null after them. Where the copy takes exactly size
    // elements of the array, it is filled without being zeroed first.
    @SuppressWarnings("unchecked")
    private E[] copyArray(int length) {
        if (length == size || size == array.length) {
            return Arrays.copyOf(array, length);
        }
        E[] copy = (E[]) new Object[length];
        System.arraycopy(array, 0, copy, 0, size);
        return copy;
    }

    @Override
    public E get(int index) {
        checkIndex(index);
        return array[index];
    }

    @Override
    public E getFirst() {
        checkIfNotEmpty();
        return array[0];
    }

    @Override
    public E getLast() {
        checkIfNotEmpty();
        return array[size - 1];
    }

    @Override
    public int size() {
        return size;
    }

    /** A list of this class with the same fields, an array of its own and no modification counted. */
    @Override
    @SuppressWarnings("unchecked")
    public Object clone() {
        ArrayList<E> copy;
        try {
            copy = (ArrayList<E>) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
        copy.array = copyArray(size);
        copy.modCount = 0;
        return copy;
    }

    @Override
    public Object[] toArray() {
        return copyArray(size);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T[] toArray(T[] a) {
        T[] target = a.length >= size ? a : (T[]) Arrays.newArray(a.getClass(), size);
        System.arraycopy(array, 0, target, 0, size);
        if (target.length > size) {
            target[size] = null;
        }
        return target;
    }

    @Override
    public E set(int index, E element) {
        checkIndex(index);
        E old = array[index];
        array[index] = element;
        return old;
    }

    @Override
    public boolean add(E element) {
        reserve(size + 1);
        array[size++] = element;
        ++modCount;
        return true;
    }

    @Override
    public void add(int index, E element) {
        checkInsertIndex(index, size);
        openGap(index, 1);
        array[index] = element;
        ++modCount;
    }

    // Frees count slots at index by moving the elements from there up, and adds them to the size.
    private void openGap(int index, int count) {
        if (count > Integer.MAX_VALUE - size) {
            throw new OutOfMemoryError("Requested array size exceeds VM limit");
        }
        reserve(size + count);
        System.arraycopy(array, index, array, index + count, size - index);
        size += count;
    }

    @Override
    public void addFirst(E element) {
        add(0, element);
    }

    @Override
    public void addLast(E element) {
        add(element);
    }

    @Override
    public E removeFirst() {
        checkIfNotEmpty();
        return remove(0);
    }

    @Override
    public E removeLast() {
        checkIfNotEmpty();
        return remove(size - 1);
    }

    private void checkIfNotEmpty() {
        if (isEmpty()) {
            throw new NoSuchElementException();
        }
    }

    @Override
    public E remove(int index) {
        checkIndex(index);
        E old = array[index];
        --size;
        System.arraycopy(array, index + 1, array, index, size - index);
        array[size] = null;
        ++modCount;
        return old;
    }

    @Override
    public boolean remove(Object o) {
        // Past any override of indexOf, which contains() asks and this does not
        // (ArrayListSearchProbe, "override").
        int index = indexWithin(o, 0, size);
        if (index >= 0) {
            remove(index);
            return true;
        } else {
            return false;
        }
    }

    @Override
    public void clear() {
        Arrays.fill(array, 0, size, null);
        size = 0;
        ++modCount;
    }

    @Override
    public boolean addAll(Collection<? extends E> c) {
        return addAll(size, c);
    }

    @Override
    public boolean addAll(int index, Collection<? extends E> c) {
        checkInsertIndex(index, size);
        Object[] added = c.toArray();
        // Counts as a modification even when there is nothing to add.
        modCount++;
        openGap(index, added.length);
        System.arraycopy(added, 0, array, index, added.length);
        return added.length != 0;
    }

    @Override
    protected void removeRange(int start, int end) {
        if (start > end) {
            throw new IndexOutOfBoundsException("From Index: " + start + " > To Index: " + end);
        }
        // arraycopy refuses a range that leaves the list, after the change is counted (fixture
        // VectorRemoveRange). An empty one inside it has nothing to move.
        modCount++;
        if (start != end || start < 0 || start > size) {
            System.arraycopy(array, end, array, start, size - end);
        }
        int kept = size - (end - start);
        Arrays.fill(array, kept, size, null);
        size = kept;
    }

    private void checkIndex(int index) {
        Objects.checkIndex(index, size);
    }

    @Override
    public void replaceAll(UnaryOperator<E> operator) {
        Objects.requireNonNull(operator);
        int expected = modCount;
        for (int i = 0; i < size; ++i) {
            // The result goes into the array as it was before the call, which the operator may replace.
            array[i] = operator.apply(array[i]);
            if (modCount != expected) {
                throw new ConcurrentModificationException();
            }
        }
        modCount++;
    }

    @Override
    public void forEach(Consumer<? super E> action) {
        // An empty list refuses null too (LibWalkProbe).
        Objects.requireNonNull(action);
        int expected = modCount;
        // The JVM walks the array and size it starts with, which shows when a subclass writes the
        // old modCount back after a change (ArrayListWalkCountProbe, "add", "grow then set").
        E[] elements = array;
        int count = size;
        for (int i = 0; i < count; i++) {
            action.accept(elements[i]);
            // No element follows a change, and a change at the last one is reported too
            // (LibWalkProbe, "add at a", "add at c").
            if (modCount != expected) {
                throw new ConcurrentModificationException();
            }
        }
    }

    // A sublist's removeIf: as the list's own, every element is tested in place before any is
    // removed, so a set() by the filter stays (fixture ArrayListKeepMutate).
    boolean removeIf(Predicate<? super E> filter, int from, int to) {
        int expected = modCount;
        int[] rejected = Arrays.matchingIndexes(array, from, to, size, filter);
        if (modCount != expected) {
            throw new ConcurrentModificationException();
        }
        if (rejected == null) {
            return false;
        }
        size = Arrays.closeGaps(array, size, rejected);
        modCount++;
        return true;
    }

    // Tests every element before removing any, so a failing filter leaves the list unchanged.
    @Override
    public boolean removeIf(Predicate<? super E> filter) {
        Objects.requireNonNull(filter);
        int expected = modCount;
        int count = size;
        int[] rejected = Arrays.matchingIndexes(array, count, filter);
        if (modCount != expected) {
            throw new ConcurrentModificationException();
        }
        if (rejected == null) {
            return false;
        }
        size = Arrays.closeGaps(array, count, rejected);
        modCount++;
        return true;
    }

    @Override
    public boolean contains(Object o) {
        return indexOf(o) >= 0;
    }

    // The searches report no change: they finish on what they started with. A sublist checks for
    // one afterwards (ArrayListSearchProbe).
    @Override
    public int indexOf(Object o) {
        return indexWithin(o, 0, size);
    }

    @Override
    public int lastIndexOf(Object o) {
        return lastIndexWithin(o, 0, size);
    }

    // The methods on a range serve the list and its sublists. Each reads the array the list had on
    // entry, so an element set in place shows and a replaced array does not. A stale sublist's range
    // may end past the array, which a search meets as an array access does.

    // The index of the first element in the range that matches o, or -1. A match is what
    // List.indexOf documents, except that o is asked about itself too (ArrayListSearches).
    final int indexWithin(Object o, int from, int to) {
        E[] items = array;
        for (int i = from; i < to; i++) {
            E element = items[i];
            if (o == null ? element == null : o.equals(element)) {
                return i;
            }
        }
        return -1;
    }

    final int lastIndexWithin(Object o, int from, int to) {
        E[] items = array;
        for (int i = to - 1; i >= from; i--) {
            E element = items[i];
            if (o == null ? element == null : o.equals(element)) {
                return i;
            }
        }
        return -1;
    }

    @Override

    public boolean removeAll(Collection<?> c) {
        Objects.requireNonNull(c);
        return removeByContains(c, true, 0, size) != 0;
    }

    @Override
    public boolean retainAll(Collection<?> c) {
        Objects.requireNonNull(c);
        return removeByContains(c, false, 0, size) != 0;
    }

    // Asks c about each element from from to to, and removes those for which it answers unwanted,
    // returning their number. Nothing moves until the last answer. If c changed the list and an
    // element is to go, that is what is thrown, even over an exception of c, and the list stays as
    // the change made it (fixture ArrayListKeepChanged). Otherwise a throw by c removes those
    // already refused and keeps the rest (fixture ArrayListBulkByContains).
    int removeByContains(Collection<?> c, boolean unwanted, int from, int to) {
        Object[] elements = array;
        int expected = modCount;
        // The elements to stay that follow the first unwanted one, in their order. Each is held as
        // it was when asked about, whatever c sets there meanwhile.
        Object[] staying = null;
        int stayingCount = 0;
        int first = 0;
        int next = from;
        int removed = 0;
        try {
            for (; next < to; next++) {
                Object element = elements[next];
                if (c.contains(element) == unwanted) {
                    if (staying == null) {
                        first = next;
                        staying = new Object[to - next - 1];
                    }
                } else if (staying != null) {
                    staying[stayingCount++] = element;
                }
            }
        } finally {
            // next is the first element without an answer.
            if (staying != null) {
                if (modCount != expected) {
                    throw new ConcurrentModificationException();
                }
                removed = next - first - stayingCount;
                System.arraycopy(staying, 0, array, first, stayingCount);
                System.arraycopy(array, next, array, first + stayingCount, size - next);
                Arrays.fill(array, size - removed, size, null);
                size -= removed;
                modCount += removed;
            }
        }
        return removed;
    }

    @Override
    public int hashCode() {
        int expected = modCount;
        int result = hashWithin(0, size);
        reportChangeSince(expected);
        return result;
    }

    // The calculation List.hashCode documents. A range past the array is refused before any call,
    // here and in equals (ArrayListSearches, "stale").
    final int hashWithin(int from, int to) {
        E[] items = array;
        if (to > items.length) {
            throw new ConcurrentModificationException();
        }
        int result = 1;
        for (int i = from; i < to; i++) {
            result = 31 * result + Objects.hashCode(items[i]);
        }
        return result;
    }

    @Override
    public boolean equals(Object o) {
        if (o == this) {
            return true;
        }
        if (!(o instanceof List<?> other)) {
            return false;
        }
        int expected = modCount;
        boolean equal;
        // Only an argument that is no subclass has its array read. Arrays.equals then answers sizes
        // that differ without a call, as the JVM does (ArrayListSearches, "equals").
        if (other.getClass() == ArrayList.class) {
            ArrayList<?> that = (ArrayList<?>) other;
            int theirs = that.modCount;
            equal = Arrays.equals(array, 0, size, that.array, 0, that.size);
            that.reportChangeSince(theirs);
        } else {
            equal = walkMatches(other, 0, size);
        }
        reportChangeSince(expected);
        return equal;
    }

    private void reportChangeSince(int count) {
        if (modCount != count) {
            throw new ConcurrentModificationException();
        }
    }

    // Whether other has the elements of the range from from to to, for equals of the list and of its sublists.
    // Walks other's iterator beside the array held before iterator() ran (ArrayListSearches).
    final boolean walkMatches(List<?> other, int from, int to) {
        E[] items = array;
        if (to > items.length) {
            throw new ConcurrentModificationException();
        }
        Iterator<?> theirs = other.iterator();
        int i = from;
        while (theirs.hasNext()) {
            if (i == to || !Objects.equals(items[i], theirs.next())) {
                return false;
            }
            i++;
        }
        return i == to;
    }

    @Override
    public void sort(Comparator<? super E> comp) {
        int expected = modCount;
        Arrays.sort(array, 0, size, comp);
        endBulkEdit(expected);
    }
}
