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
 *  Changed by the brolgac project: renamed from TeaVM's TUnmodifiableSequencedEntrySet to java.util.UnmodifiableSequencedEntrySet,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;


class UnmodifiableSequencedEntrySet<K, V> extends UnmodifiableEntrySet<K, V>
        implements SequencedSet<Map.Entry<K, V>> {
    private final boolean emptyReportsAbsence;

    UnmodifiableSequencedEntrySet(SequencedSet<? extends Map.Entry<? extends K, ? extends V>> underlyingSet) {
        this(underlyingSet, false);
    }

    UnmodifiableSequencedEntrySet(SequencedSet<? extends Map.Entry<? extends K, ? extends V>> underlyingSet,
            boolean emptyReportsAbsence) {
        super(underlyingSet);
        this.emptyReportsAbsence = emptyReportsAbsence;
    }

    private SequencedSet<? extends Map.Entry<K, V>> underlyingSequencedSet() {
        return (SequencedSet<? extends Map.Entry<K, V>>) underlyingCollection;
    }

    @Override
    public SequencedSet<Map.Entry<K, V>> reversed() {
        return new UnmodifiableSequencedEntrySet<>(underlyingSequencedSet().reversed(), emptyReportsAbsence);
    }

    @Override
    public Map.Entry<K, V> getFirst() {
        return wrap(underlyingSequencedSet().getFirst());
    }

    @Override
    public Map.Entry<K, V> getLast() {
        return wrap(underlyingSequencedSet().getLast());
    }

    @Override
    public void addFirst(Map.Entry<K, V> e) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void addLast(Map.Entry<K, V> e) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Map.Entry<K, V> removeFirst() {
        if (emptyReportsAbsence) {
            getFirst();
        }
        throw new UnsupportedOperationException();
    }

    @Override
    public Map.Entry<K, V> removeLast() {
        if (emptyReportsAbsence) {
            getLast();
        }
        throw new UnsupportedOperationException();
    }
}
