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
        Object[] elements = c.toArray();
        array = (E[]) new Object[elements.length];
        System.arraycopy(elements, 0, array, 0, elements.length);
        size = elements.length;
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

    public void ensureCapacity(int minCapacity) {
        if (array.length < minCapacity) {
            int newLength = array.length < Integer.MAX_VALUE / 2
                    ? Math.max(minCapacity, Math.max(array.length * 2, 5))
                    : Integer.MAX_VALUE;
            array = copyArray(newLength);
        }
    }

    // Copies the elements into a new Object[], which Arrays.copyOf would make through reflection.
    @SuppressWarnings("unchecked")
    private E[] copyArray(int length) {
        Object[] copy = new Object[length];
        System.arraycopy(array, 0, copy, 0, size);
        return (E[]) copy;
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

    @SuppressWarnings("unchecked")
    public Object clone() {
        try {
            ArrayList<E> copy = (ArrayList<E>) super.clone();
            copy.array = copyArray(size);
            copy.modCount = 0;
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new InternalError(e);
        }
    }

    @Override
    public Object[] toArray() {
        return copyArray(size);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T[] toArray(T[] a) {
        if (a.length < size) {
            return (T[]) Arrays.copyOf(array, size, a.getClass());
        }
        System.arraycopy(array, 0, a, 0, size);
        if (a.length > size) {
            a[size] = null;
        }
        return a;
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
        ensureCapacity(size + 1);
        array[size++] = element;
        ++modCount;
        return true;
    }

    @Override
    public void add(int index, E element) {
        checkInsertIndex(index, size);
        ensureCapacity(size + 1);
        for (int i = size; i > index; --i) {
            array[i] = array[i - 1];
        }
        array[index] = element;
        ++size;
        ++modCount;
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
        for (int i = index; i < size; ++i) {
            array[i] = array[i + 1];
        }
        array[size] = null;
        ++modCount;
        return old;
    }

    @Override
    public boolean remove(Object o) {
        int index = indexOf(o);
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
        // A snapshot first, so a list can add itself.
        Object[] added = c.toArray();
        ++modCount;
        int gap = added.length;
        if (gap == 0) {
            return false;
        }
        ensureCapacity(size + gap);
        System.arraycopy(array, index, array, index + gap, size - index);
        System.arraycopy(added, 0, array, index, gap);
        size += gap;
        return true;
    }

    @Override
    protected void removeRange(int start, int end) {
        if (start > end) {
            throw new IndexOutOfBoundsException("From Index: " + start + " > To Index: " + end);
        }
        if (start < 0 || end > size) {
            throw new IndexOutOfBoundsException();
        }
        ++modCount;
        if (start == end) {
            return;
        }
        for (int i = end; i < size; ++i) {
            array[start++] = array[end++];
        }
        Arrays.fill(array, start, end, null);
        size -= end - start;
    }

    private void checkIndex(int index) {
        Objects.checkIndex(index, size);
    }

    @Override
    public void replaceAll(UnaryOperator<E> operator) {
        Objects.requireNonNull(operator);
        int expectedModCount = modCount;
        int end = size;
        for (int i = 0; i < end; ++i) {
            array[i] = operator.apply(array[i]);
            if (modCount != expectedModCount) {
                throw new ConcurrentModificationException();
            }
        }
        modCount++;
    }

    @Override
    public void forEach(Consumer<? super E> action) {
        Objects.requireNonNull(action);
        int expectedModCount = modCount;
        int end = size;
        for (int i = 0; i < end; i++) {
            action.accept(array[i]);
            if (modCount != expectedModCount) {
                throw new ConcurrentModificationException();
            }
        }
    }

    // Tests every element before removing any, so a failing filter leaves the list unchanged.
    @Override
    public boolean removeIf(Predicate<? super E> filter) {
        Objects.requireNonNull(filter);
        int expectedModCount = modCount;
        int end = size;
        boolean[] matched = new boolean[end];
        int count = 0;
        for (int i = 0; i < end; i++) {
            if (filter.test(array[i])) {
                matched[i] = true;
                count++;
            }
        }
        if (modCount != expectedModCount) {
            throw new ConcurrentModificationException();
        }
        if (count == 0) {
            return false;
        }
        int kept = 0;
        for (int i = 0; i < end; i++) {
            if (!matched[i]) {
                array[kept++] = array[i];
            }
        }
        Arrays.fill(array, kept, end, null);
        size = kept;
        modCount++;
        return true;
    }

    @Override
    public int hashCode() {
        int result = 1;
        for (int i = 0; i < size; i++) {
            result = 31 * result + Objects.hashCode(array[i]);
        }
        return result;
    }

    @Override
    public void sort(Comparator<? super E> comp) {
        int expectedModCount = modCount;
        Arrays.sort(array, 0, size, comp);
        if (modCount != expectedModCount) {
            throw new ConcurrentModificationException();
        }
        modCount++;
    }
}
