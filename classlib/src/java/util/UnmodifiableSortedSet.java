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
 *  Changed by the brolgac project: renamed from TeaVM's TUnmodifiableSortedSet to java.util.UnmodifiableSortedSet,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

class UnmodifiableSortedSet<E> extends UnmodifiableSequencedSet<E> implements SortedSet<E> {
    UnmodifiableSortedSet(SortedSet<E> underlyingSet) {
        super(underlyingSet);
    }

    @SuppressWarnings("unchecked")
    private SortedSet<E> underlyingSortedSet() {
        return (SortedSet<E>) underlyingCollection;
    }

    @Override
    public Comparator<? super E> comparator() {
        return underlyingSortedSet().comparator();
    }

    @Override
    public SortedSet<E> subSet(E fromElement, E toElement) {
        return new UnmodifiableSortedSet<>(underlyingSortedSet().subSet(fromElement, toElement));
    }

    @Override
    public SortedSet<E> headSet(E toElement) {
        return new UnmodifiableSortedSet<>(underlyingSortedSet().headSet(toElement));
    }

    @Override
    public SortedSet<E> tailSet(E fromElement) {
        return new UnmodifiableSortedSet<>(underlyingSortedSet().tailSet(fromElement));
    }

    @Override
    public E first() {
        return underlyingSortedSet().first();
    }

    @Override
    public E last() {
        return underlyingSortedSet().last();
    }

    /**
     * An empty set has no first element, so it throws {@code NoSuchElementException} as
     * {@code SequencedCollection.removeFirst} documents; any other set refuses the removal.
     */
    @Override
    public E removeFirst() {
        if (isEmpty()) {
            throw new NoSuchElementException();
        }
        throw new UnsupportedOperationException();
    }

    /** As {@link #removeFirst}, from the other end. */
    @Override
    public E removeLast() {
        if (isEmpty()) {
            throw new NoSuchElementException();
        }
        throw new UnsupportedOperationException();
    }

    @Override
    public SortedSet<E> reversed() {
        return new UnmodifiableSortedSet<>(underlyingSortedSet().reversed());
    }
}
