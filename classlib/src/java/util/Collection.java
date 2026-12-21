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
 *  Changed by the brolgac project: renamed from TeaVM's TCollection to java.util.Collection,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

public interface Collection<E> extends Iterable<E> {
    int size();

    boolean isEmpty();

    boolean contains(Object o);

    Object[] toArray();

    <T> T[] toArray(T[] a);

    default <T> T[] toArray(IntFunction<T[]> gen) {
        return toArray(gen.apply(0));
    }

    boolean add(E e);

    boolean remove(Object o);

    boolean containsAll(Collection<?> c);

    boolean addAll(Collection<? extends E> c);

    boolean removeAll(Collection<?> c);

    boolean retainAll(Collection<?> c);

    void clear();

    // brolgac: late-binding. A RandomAccess list is read by position, as List documents; any other
    // collection through its iterator.
    @Override
    @SuppressWarnings("unchecked")
    default Spliterator<E> spliterator() {
        if (this instanceof List && this instanceof RandomAccess) {
            return IndexSpliterator.of((List<E>) this);
        }
        return Spliterators.__jrtOver(this, __jrtCharacteristics(), __jrtComparator());
    }

    /**
     * What this collection's spliterator and stream report. A stream knows its size only when SIZED
     * is here. The interfaces are tested here rather than each giving its own default, because a
     * class that is both a List and a Set would inherit two.
     */
    default int __jrtCharacteristics() {
        int sized = Spliterator.SIZED | Spliterator.SUBSIZED;
        if (this instanceof SortedSet) {
            return sized | Spliterator.DISTINCT | Spliterator.SORTED | Spliterator.ORDERED;
        }
        if (this instanceof Set) {
            return sized | Spliterator.DISTINCT;
        }
        if (this instanceof List) {
            return sized | Spliterator.ORDERED;
        }
        return sized;
    }

    /** The order SORTED refers to, null for natural order. */
    @SuppressWarnings("unchecked")
    default Comparator<? super E> __jrtComparator() {
        return this instanceof SortedSet ? ((SortedSet<E>) this).comparator() : null;
    }

    // brolgac: library collections override __jrtStream() to read their elements directly. The
    // compiler gives a program's collection that overrides spliterator() the static form instead.
    default Stream<E> stream() {
        return __jrtStream();
    }

    default Stream<E> __jrtStream() {
        return Stream.__jrtFromCollection(this);
    }

    static <T> Stream<T> __jrtStream(Collection<T> collection) {
        return StreamSupport.stream(collection.spliterator(), false);
    }

    default Stream<E> parallelStream() {
        return StreamSupport.stream(spliterator(), true);
    }

    default boolean removeIf(Predicate<? super E> filter) {
        Objects.requireNonNull(filter);
        Iterator<E> iterator = iterator();
        boolean removed = false;

        while (iterator.hasNext()) {
            E element = iterator.next();
            boolean match = filter.test(element);

            if (match) {
                iterator.remove();
                removed = true;
            }
        }

        return removed;
    }
}
