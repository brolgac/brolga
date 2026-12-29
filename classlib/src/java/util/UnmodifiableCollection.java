/*
 *  Copyright 2026 Alexey Andreev.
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
 *  Changed by the brolgac project: renamed from TeaVM's TUnmodifiableCollection to java.util.UnmodifiableCollection,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.io.Serializable;
import java.util.stream.Stream;
import java.util.function.Predicate;

class UnmodifiableCollection<E> extends AbstractCollection<E> implements Serializable {
    final Collection<? extends E> underlyingCollection;

    UnmodifiableCollection(Collection<? extends E> underlyingCollection) {
        this.underlyingCollection = underlyingCollection;
    }

    @Override
    public Iterator<E> iterator() {
        return new UnmodifiableIterator<>(underlyingCollection.iterator());
    }

    // brolgac: the spliterator and stream are the underlying collection's.
    @Override
    @SuppressWarnings("unchecked")
    public Spliterator<E> spliterator() {
        return (Spliterator<E>) underlyingCollection.spliterator();
    }

    @Override
    @SuppressWarnings("unchecked")
    public Stream<E> stream() {
        return (Stream<E>) underlyingCollection.stream();
    }

    @Override
    @SuppressWarnings("unchecked")
    public Stream<E> parallelStream() {
        return (Stream<E>) underlyingCollection.parallelStream();
    }

    @Override
    public int __jrtCharacteristics() {
        return underlyingCollection.__jrtCharacteristics();
    }

    @Override
    @SuppressWarnings("unchecked")
    public Comparator<? super E> __jrtComparator() {
        return (Comparator<? super E>) underlyingCollection.__jrtComparator();
    }

    @Override
    public int size() {
        return underlyingCollection.size();
    }

    @Override
    public boolean isEmpty() {
        return underlyingCollection.isEmpty();
    }

    @Override
    public boolean contains(Object o) {
        return underlyingCollection.contains(o);
    }

    @Override
    public boolean containsAll(Collection<?> c) {
        return underlyingCollection.containsAll(c);
    }

    @Override
    public boolean remove(Object o) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean addAll(Collection<? extends E> c) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean removeAll(Collection<?> c) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean retainAll(Collection<?> c) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean removeIf(Predicate<? super E> filter) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void clear() {
        throw new UnsupportedOperationException();
    }

    @Override
    public String toString() {
        return underlyingCollection.toString();
    }
}
