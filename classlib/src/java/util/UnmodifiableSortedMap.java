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
 *  Changed by the brolgac project: renamed from TeaVM's TUnmodifiableSortedMap to java.util.UnmodifiableSortedMap,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

class UnmodifiableSortedMap<K, V> extends UnmodifiableSequencedMap<K, V> implements SortedMap<K, V> {
    UnmodifiableSortedMap(SortedMap<K, ? extends V> underlyingMap) {
        super(underlyingMap);
    }

    @SuppressWarnings("unchecked")
    private SortedMap<K, ? extends V> underlyingSortedMap() {
        return (SortedMap<K, ? extends V>) underlyingMap;
    }

    @Override
    public Comparator<? super K> comparator() {
        return underlyingSortedMap().comparator();
    }

    @Override
    public SortedMap<K, V> subMap(K fromKey, K toKey) {
        return new UnmodifiableSortedMap<>(underlyingSortedMap().subMap(fromKey, toKey));
    }

    @Override
    public SortedMap<K, V> headMap(K toKey) {
        return new UnmodifiableSortedMap<>(underlyingSortedMap().headMap(toKey));
    }

    @Override
    public SortedMap<K, V> tailMap(K fromKey) {
        return new UnmodifiableSortedMap<>(underlyingSortedMap().tailMap(fromKey));
    }

    @Override
    public K firstKey() {
        return underlyingSortedMap().firstKey();
    }

    @Override
    public K lastKey() {
        return underlyingSortedMap().lastKey();
    }

    /** A sorted map with no entries has none to take, as {@code SequencedMap.pollFirstEntry} says. */
    @Override
    public Map.Entry<K, V> pollFirstEntry() {
        if (isEmpty()) {
            return null;
        }
        throw new UnsupportedOperationException();
    }

    @Override
    public Map.Entry<K, V> pollLastEntry() {
        if (isEmpty()) {
            return null;
        }
        throw new UnsupportedOperationException();
    }

    // brolgac: SortedMap's view over this wrapper, so writes through it are refused.
    @Override
    public SortedMap<K, V> reversed() {
        return SortedMap.super.reversed();
    }
}
