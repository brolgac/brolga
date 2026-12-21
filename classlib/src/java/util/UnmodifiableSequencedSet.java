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
 *  Changed by the brolgac project: renamed from TeaVM's TUnmodifiableSequencedSet to java.util.UnmodifiableSequencedSet,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;


class UnmodifiableSequencedSet<E> extends UnmodifiableSet<E> implements SequencedSet<E> {
    UnmodifiableSequencedSet(SequencedSet<? extends E> underlyingSet) {
        super(underlyingSet);
    }

    private SequencedSet<? extends E> underlyingSequencedSet() {
        return (SequencedSet<? extends E>) underlyingCollection;
    }

    @Override
    public SequencedSet<E> reversed() {
        return new UnmodifiableSequencedSet<>(underlyingSequencedSet().reversed());
    }

    @Override
    public E getFirst() {
        return underlyingSequencedSet().getFirst();
    }

    @Override
    public E getLast() {
        return underlyingSequencedSet().getLast();
    }

    @Override
    public void addFirst(E e) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void addLast(E e) {
        throw new UnsupportedOperationException();
    }

    @Override
    public E removeFirst() {
        throw new UnsupportedOperationException();
    }

    @Override
    public E removeLast() {
        throw new UnsupportedOperationException();
    }
}
