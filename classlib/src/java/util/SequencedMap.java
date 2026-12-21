/*
 *  Copyright 2023 ihromant.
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
 *  Changed by the brolgac project: renamed from TeaVM's TSequencedMap to java.util.SequencedMap,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

public interface SequencedMap<K, V> extends Map<K, V> {
    SequencedMap<K, V> reversed();

    private static <K, V> Map.Entry<K, V> clone(Map.Entry<K, V> entry) {
        return new AbstractMap.SimpleImmutableEntry<>(entry);
    }

    default Map.Entry<K, V> firstEntry() {
        var it = entrySet().iterator();
        return it.hasNext() ? clone(it.next()) : null;
    }

    default Map.Entry<K, V> lastEntry() {
        var it = reversed().entrySet().iterator();
        return it.hasNext() ? clone(it.next()) : null;
    }

    default Map.Entry<K, V> pollFirstEntry() {
        var it = entrySet().iterator();
        if (it.hasNext()) {
            var entry = clone(it.next());
            it.remove();
            return entry;
        } else {
            return null;
        }
    }

    default Map.Entry<K, V> pollLastEntry() {
        var it = reversed().entrySet().iterator();
        if (it.hasNext()) {
            var entry = clone(it.next());
            it.remove();
            return entry;
        } else {
            return null;
        }
    }

    default V putFirst(K k, V v) {
        throw new UnsupportedOperationException();
    }

    default V putLast(K k, V v) {
        throw new UnsupportedOperationException();
    }

    default SequencedSet<K> sequencedKeySet() {
        return new SequencedMapViews.KeySet<>(this);
    }

    default SequencedCollection<V> sequencedValues() {
        return new SequencedMapViews.Values<>(this);
    }

    default SequencedSet<Map.Entry<K, V>> sequencedEntrySet() {
        return new SequencedMapViews.EntrySet<>(this);
    }
}
