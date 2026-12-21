/*
 *  Copyright 2015 Alexey Andreev.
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
 *  Changed by the brolgac project: renamed from TeaVM's TVector to java.util.Vector,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.util.stream.Stream;
import java.util.Arrays;
import java.util.Objects;
import java.io.Serializable;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

public class Vector<E> extends AbstractList<E> implements List<E>, RandomAccess, Cloneable, Serializable {
    protected int elementCount;
    protected Object[] elementData;
    protected int capacityIncrement;
    private static final int DEFAULT_SIZE = 10;

    public Vector() {
        this(DEFAULT_SIZE, 0);
    }

    public Vector(int capacity) {
        this(capacity, 0);
    }

    public Vector(int capacity, int capacityIncrement) {
        if (capacity < 0) {
            throw new IllegalArgumentException("Illegal Capacity: " + capacity);
        }
        elementData = new Object[capacity];
        elementCount = 0;
        this.capacityIncrement = capacityIncrement;
    }

    public Vector(Collection<? extends E> collection) {
        this(collection.size(), 0);
        Iterator<? extends E> it = collection.iterator();
        while (it.hasNext()) {
            elementData[elementCount++] = it.next();
        }
    }

    // brolgac: the stream reads the fields, as spliterator() does.
    @Override
    public Stream<E> __jrtStream() {
        return Stream.__jrtFromCollection(new StreamElements<E>(this) {
            @Override
            public int size() {
                return elementCount;
            }

            @Override
            public Iterator<E> iterator() {
                return new Iterator<E>() {
                    private final int expected = Vector.this.modCount;
                    private int next;

                    @Override
                    public boolean hasNext() {
                        return next < elementCount;
                    }

                    @Override
                    @SuppressWarnings("unchecked")
                    public E next() {
                        if (Vector.this.modCount != expected) {
                            throw new ConcurrentModificationException();
                        }
                        return (E) elementData[next++];
                    }
                };
            }
        });
    }

    @Override
    public Spliterator<E> spliterator() {
        return new IndexSpliterator<>(new IndexSpliterator.Source<E>() {
            @Override
            public int size() {
                return elementCount;
            }

            @Override
            public int modCount() {
                return Vector.this.modCount;
            }

            @Override
            @SuppressWarnings("unchecked")
            public E get(int index) {
                return (E) elementData[index];
            }
        }, __jrtCharacteristics());
    }

    @Override
    public void add(int location, E object) {
        insertElementAt(object, location);
    }

    @Override
    public synchronized boolean add(E object) {
        if (elementCount == elementData.length) {
            growByOne();
        }
        elementData[elementCount++] = object;
        modCount++;
        return true;
    }

    @Override
    public synchronized boolean addAll(int location, Collection<? extends E> collection) {
        if (0 <= location && location <= elementCount) {
            // A snapshot first, so a vector can add itself.
            return insertAll(location, collection.toArray());
        }
        throw new ArrayIndexOutOfBoundsException(location);
    }

    // brolgac: the JVM asks the collection for its array before it locks the vector (the lock
    // map's callback column).
    @Override
    public boolean addAll(Collection<? extends E> collection) {
        Object[] added = collection.toArray();
        synchronized (this) {
            return insertAll(elementCount, added);
        }
    }

    /** Inserts {@code added} at {@code location}, under the lock. */
    private boolean insertAll(int location, Object[] added) {
        modCount++;
        int size = added.length;
        if (size == 0) {
            return false;
        }
        int required = size - (elementData.length - elementCount);
        if (required > 0) {
            growBy(required);
        }
        int count = elementCount - location;
        if (count > 0) {
            System.arraycopy(elementData, location, elementData, location + size, count);
        }
        System.arraycopy(added, 0, elementData, location, size);
        elementCount += size;
        return true;
    }

    public synchronized void addElement(E object) {
        if (elementCount == elementData.length) {
            growByOne();
        }
        elementData[elementCount++] = object;
        modCount++;
    }

    public synchronized int capacity() {
        return elementData.length;
    }

    @Override
    public void clear() {
        removeAllElements();
    }

    @Override
    @SuppressWarnings("unchecked")
    public synchronized Object clone() {
        try {
            Vector<E> vector = (Vector<E>) super.clone();
            vector.elementData = Arrays.copyOf(elementData, elementCount);
            vector.modCount = 0;
            return vector;
        } catch (CloneNotSupportedException e) {
            throw new InternalError(e);
        }
    }

    @Override
    public boolean contains(Object object) {
        return indexOf(object, 0) != -1;
    }

    @Override
    public synchronized boolean containsAll(Collection<?> collection) {
        return super.containsAll(collection);
    }

    public synchronized void copyInto(Object[] elements) {
        System.arraycopy(elementData, 0, elements, 0, elementCount);
    }

    @SuppressWarnings("unchecked")
    public synchronized E elementAt(int location) {
        if (location < elementCount) {
            return (E) elementData[location];
        }
        throw new ArrayIndexOutOfBoundsException(location + " >= " + elementCount);
    }

    public Enumeration<E> elements() {
        return new Enumeration<E>() {
            int pos;

            @Override
            public boolean hasMoreElements() {
                return pos < elementCount;
            }

            @Override
            @SuppressWarnings("unchecked")
            public E nextElement() {
                synchronized (Vector.this) {
                    if (pos < elementCount) {
                        return (E) elementData[pos++];
                    }
                }
                throw new NoSuchElementException("Vector Enumeration");
            }
        };
    }

    public synchronized void ensureCapacity(int minimumCapacity) {
        if (minimumCapacity > 0) {
            modCount++;
        }
        if (elementData.length < minimumCapacity) {
            int next = (capacityIncrement <= 0 ? elementData.length : capacityIncrement) + elementData.length;
            grow(Math.max(minimumCapacity, next));
        }
    }

    @Override
    public synchronized boolean equals(Object object) {
        if (this == object) {
            return true;
        }
        if (object instanceof List) {
            List<?> list = (List<?>) object;
            if (list.size() != elementCount) {
                return false;
            }

            int index = 0;
            Iterator<?> it = list.iterator();
            while (it.hasNext()) {
                Object e1 = elementData[index++];
                Object e2 = it.next();
                if (!Objects.equals(e1, e2)) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    public synchronized E firstElement() {
        if (elementCount > 0) {
            return (E) elementData[0];
        }
        throw new NoSuchElementException();
    }

    @Override
    @SuppressWarnings("unchecked")
    public synchronized E get(int location) {
        if (location >= elementCount) {
            throw new ArrayIndexOutOfBoundsException(location);
        }
        return (E) elementData[location];
    }

    private void grow(int newCapacity) {
        Object[] newData = new Object[newCapacity];
        System.arraycopy(elementData, 0, newData, 0, elementCount);
        elementData = newData;
    }

    /**
     * JIT optimization
     */
    private void growByOne() {
        int adding = 0;
        if (capacityIncrement <= 0) {
            adding = elementData.length;
            if (adding == 0) {
                adding = 1;
            }
        } else {
            adding = capacityIncrement;
        }

        Object[] newData = new Object[elementData.length + adding];
        System.arraycopy(elementData, 0, newData, 0, elementCount);
        elementData = newData;
    }

    private void growBy(int required) {
        // The usual growth step, or the shortfall when that is larger.
        int adding = Math.max(required, capacityIncrement > 0 ? capacityIncrement : elementData.length);
        Object[] newData = new Object[elementData.length + adding];
        System.arraycopy(elementData, 0, newData, 0, elementCount);
        elementData = newData;
    }

    @Override
    public synchronized int hashCode() {
        int result = 1;
        for (int i = 0; i < elementCount; i++) {
            result = 31 * result + Objects.hashCode(elementData[i]);
        }
        return result;
    }

    @Override
    public int indexOf(Object object) {
        return indexOf(object, 0);
    }

    public synchronized int indexOf(Object object, int location) {
        if (object != null) {
            for (int i = location; i < elementCount; i++) {
                if (object.equals(elementData[i])) {
                    return i;
                }
            }
        } else {
            for (int i = location; i < elementCount; i++) {
                if (elementData[i] == null) {
                    return i;
                }
            }
        }
        return -1;
    }

    public synchronized void insertElementAt(E object, int location) {
        modCount++;
        if (location > elementCount) {
            throw new ArrayIndexOutOfBoundsException(location + " > " + elementCount);
        }
        if (elementCount == elementData.length) {
            growByOne();
        }
        // A negative location fails in the copy, as on the JDK.
        System.arraycopy(elementData, location, elementData, location + 1, elementCount - location);
        elementData[location] = object;
        elementCount++;
    }

    @Override
    public synchronized boolean isEmpty() {
        return elementCount == 0;
    }

    @SuppressWarnings("unchecked")
    public synchronized E lastElement() {
        if (isEmpty()) {
            throw new NoSuchElementException();
        }
        return (E) elementData[elementCount - 1];
    }

    @Override
    public synchronized int lastIndexOf(Object object) {
        return lastIndexOf(object, elementCount - 1);
    }

    public synchronized int lastIndexOf(Object object, int location) {
        if (location < 0) {
            return -1;
        } else if (location < elementCount) {
            if (object != null) {
                for (int i = location; i >= 0; i--) {
                    if (object.equals(elementData[i])) {
                        return i;
                    }
                }
            } else {
                for (int i = location; i >= 0; i--) {
                    if (elementData[i] == null) {
                        return i;
                    }
                }
            }
            return -1;
        }
        throw new IndexOutOfBoundsException(location + " >= " + elementCount);
    }

    @SuppressWarnings("unchecked")
    @Override
    public synchronized E remove(int location) {
        if (location < elementCount) {
            E result = (E) elementData[location];
            elementCount--;
            int size = elementCount - location;
            if (size > 0) {
                System.arraycopy(elementData, location + 1, elementData, location, size);
            }
            elementData[elementCount] = null;
            modCount++;
            return result;
        }
        throw new ArrayIndexOutOfBoundsException(location);
    }

    @Override
    public boolean remove(Object object) {
        return removeElement(object);
    }

    @Override
    public synchronized boolean removeAll(Collection<?> collection) {
        return super.removeAll(collection);
    }

    public synchronized void removeAllElements() {
        for (int i = 0; i < elementCount; i++) {
            elementData[i] = null;
        }
        modCount++;
        elementCount = 0;
    }

    public synchronized boolean removeElement(Object object) {
        int index = indexOf(object, 0);
        if (index == -1) {
            return false;
        }
        removeElementAt(index);
        return true;
    }

    public synchronized void removeElementAt(int location) {
        if (location >= elementCount) {
            throw new ArrayIndexOutOfBoundsException(location + " >= " + elementCount);
        }
        if (location >= 0) {
            elementCount--;
            int size = elementCount - location;
            if (size > 0) {
                System.arraycopy(elementData, location + 1, elementData, location, size);
            }
            elementData[elementCount] = null;
            modCount++;
        } else {
            throw new ArrayIndexOutOfBoundsException(location);
        }
    }

    @Override
    protected void removeRange(int start, int end) {
        if (start >= 0 && start <= end && end <= elementCount) {
            if (start == end) {
                return;
            }
            if (end != elementCount) {
                System.arraycopy(elementData, end, elementData, start, elementCount - end);
                int newCount = elementCount - (end - start);
                Arrays.fill(elementData, newCount, elementCount, null);
                elementCount = newCount;
            } else {
                Arrays.fill(elementData, start, elementCount, null);
                elementCount = start;
            }
            modCount++;
        } else {
            throw new IndexOutOfBoundsException();
        }
    }

    @Override
    public synchronized boolean retainAll(Collection<?> collection) {
        return super.retainAll(collection);
    }

    @SuppressWarnings("unchecked")
    @Override
    public synchronized E set(int location, E object) {
        if (location < elementCount) {
            E result = (E) elementData[location];
            elementData[location] = object;
            return result;
        }
        throw new ArrayIndexOutOfBoundsException(location);
    }

    public synchronized void setElementAt(E object, int location) {
        if (location < elementCount) {
            elementData[location] = object;
        } else {
            throw new ArrayIndexOutOfBoundsException(location + " >= " + elementCount);
        }
    }

    public synchronized void setSize(int length) {
        if (length < 0) {
            throw new ArrayIndexOutOfBoundsException();
        }
        if (length == elementCount) {
            return;
        }
        ensureCapacity(length);
        if (elementCount > length) {
            Arrays.fill(elementData, length, elementCount, null);
        }
        elementCount = length;
        modCount++;
    }

    @Override
    public synchronized int size() {
        return elementCount;
    }

    @Override
    public synchronized Object[] toArray() {
        Object[] result = new Object[elementCount];
        System.arraycopy(elementData, 0, result, 0, elementCount);
        return result;
    }

    @Override
    @SuppressWarnings("unchecked")
    public synchronized <T> T[] toArray(T[] contents) {
        if (elementCount > contents.length) {
            return (T[]) Arrays.copyOf(elementData, elementCount, contents.getClass());
        }
        System.arraycopy(elementData, 0, contents, 0, elementCount);
        if (elementCount < contents.length) {
            contents[elementCount] = null;
        }
        return contents;
    }

    @Override
    public synchronized String toString() {
        if (elementCount == 0) {
            return "[]";
        }
        int length = elementCount - 1;
        StringBuilder buffer = new StringBuilder();
        buffer.append('[');
        for (int i = 0; i < length; i++) {
            if (elementData[i] == this) {
                buffer.append("(this Collection)");
            } else {
                buffer.append(elementData[i]);
            }
            buffer.append(", ");
        }
        if (elementData[length] == this) {
            buffer.append("(this Collection)");
        } else {
            buffer.append(elementData[length]);
        }
        buffer.append(']');
        return buffer.toString();
    }

    // brolgac: the iterators lock the vector in the calls that read or change it, and not in
    // hasNext, hasPrevious and the index queries, as the JVM's lock map shows.

    @Override
    public synchronized Iterator<E> iterator() {
        return new Itr(0);
    }

    @Override
    public synchronized ListIterator<E> listIterator() {
        return new Itr(0);
    }

    @Override
    public synchronized ListIterator<E> listIterator(int index) {
        if (index < 0 || index > elementCount) {
            throw new IndexOutOfBoundsException("Index: " + index);
        }
        return new Itr(index);
    }

    /** A sublist that locks this vector, as a synchronized list's sublist does. */
    @Override
    public synchronized List<E> subList(int fromIndex, int toIndex) {
        return SynchronizedCollections.OfList.of(super.subList(fromIndex, toIndex), this);
    }

    @SuppressWarnings("unchecked")
    private final class Itr implements ListIterator<E> {
        private int cursor;
        private int last = -1;
        private int expectedModCount = modCount;

        Itr(int cursor) {
            this.cursor = cursor;
        }

        @Override
        public boolean hasNext() {
            return cursor != elementCount;
        }

        @Override
        public boolean hasPrevious() {
            return cursor != 0;
        }

        @Override
        public int nextIndex() {
            return cursor;
        }

        @Override
        public int previousIndex() {
            return cursor - 1;
        }

        @Override
        public E next() {
            synchronized (Vector.this) {
                checkModification();
                if (cursor >= elementCount) {
                    throw new NoSuchElementException();
                }
                last = cursor;
                return (E) elementData[cursor++];
            }
        }

        @Override
        public E previous() {
            synchronized (Vector.this) {
                checkModification();
                if (cursor <= 0) {
                    throw new NoSuchElementException();
                }
                last = --cursor;
                return (E) elementData[cursor];
            }
        }

        @Override
        public void remove() {
            if (last == -1) {
                throw new IllegalStateException();
            }
            synchronized (Vector.this) {
                checkModification();
                Vector.this.remove(last);
                expectedModCount = modCount;
            }
            if (last < cursor) {
                cursor--;
            }
            last = -1;
        }

        @Override
        public void set(E e) {
            if (last == -1) {
                throw new IllegalStateException();
            }
            synchronized (Vector.this) {
                checkModification();
                Vector.this.set(last, e);
            }
        }

        @Override
        public void add(E e) {
            synchronized (Vector.this) {
                checkModification();
                Vector.this.add(cursor++, e);
                expectedModCount = modCount;
            }
            last = -1;
        }

        @Override
        public void forEachRemaining(Consumer<? super E> action) {
            Objects.requireNonNull(action);
            synchronized (Vector.this) {
                while (cursor < elementCount) {
                    checkModification();
                    last = cursor;
                    action.accept((E) elementData[cursor++]);
                }
                checkModification();
            }
        }

        private void checkModification() {
            if (modCount != expectedModCount) {
                throw new ConcurrentModificationException();
            }
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public synchronized void forEach(Consumer<? super E> action) {
        Objects.requireNonNull(action);
        int expectedModCount = modCount;
        int end = elementCount;
        for (int i = 0; i < end; i++) {
            action.accept((E) elementData[i]);
            if (modCount != expectedModCount) {
                throw new ConcurrentModificationException();
            }
        }
    }

    // Tests every element before removing any, so a failing filter leaves the vector unchanged.
    @Override
    @SuppressWarnings("unchecked")
    public synchronized boolean removeIf(Predicate<? super E> filter) {
        Objects.requireNonNull(filter);
        int expectedModCount = modCount;
        int end = elementCount;
        boolean[] matched = new boolean[end];
        int count = 0;
        for (int i = 0; i < end; i++) {
            if (filter.test((E) elementData[i])) {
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
                elementData[kept++] = elementData[i];
            }
        }
        Arrays.fill(elementData, kept, end, null);
        elementCount = kept;
        modCount++;
        return true;
    }

    @Override
    @SuppressWarnings("unchecked")
    public synchronized void replaceAll(UnaryOperator<E> operator) {
        Objects.requireNonNull(operator);
        int expectedModCount = modCount;
        int end = elementCount;
        for (int i = 0; i < end; i++) {
            elementData[i] = operator.apply((E) elementData[i]);
            if (modCount != expectedModCount) {
                throw new ConcurrentModificationException();
            }
        }
        modCount++;
    }

    @Override
    @SuppressWarnings("unchecked")
    public synchronized void sort(Comparator<? super E> c) {
        int expectedModCount = modCount;
        Arrays.sort((E[]) elementData, 0, elementCount, c);
        if (modCount != expectedModCount) {
            throw new ConcurrentModificationException();
        }
        modCount++;
    }

    public synchronized void trimToSize() {
        modCount++;
        if (elementData.length != elementCount) {
            grow(elementCount);
        }
    }
}
