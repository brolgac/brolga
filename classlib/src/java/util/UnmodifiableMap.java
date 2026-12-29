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
 *  Changed by the brolgac project: renamed from TeaVM's TUnmodifiableMap to java.util.UnmodifiableMap,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.io.Serializable;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

class UnmodifiableMap<K, V> extends AbstractMap<K, V> implements Serializable {
    final Map<? extends K, ? extends V> underlyingMap;
    private Set<Entry<K, V>> entrySetCache;

    UnmodifiableMap(Map<? extends K, ? extends V> underlyingMap) {
        this.underlyingMap = underlyingMap;
    }

    Set<K> createKeySet() {
        return new UnmodifiableSet<>(underlyingMap.keySet());
    }

    Collection<V> createValues() {
        return new UnmodifiableCollection<>(underlyingMap.values());
    }

    Set<Entry<K, V>> createEntrySet() {
        return new UnmodifiableEntrySet<>(underlyingMap.entrySet());
    }

    @Override
    public Set<Entry<K, V>> entrySet() {
        if (entrySetCache == null) {
            entrySetCache = createEntrySet();
        }
        return entrySetCache;
    }

    @Override
    public Set<K> keySet() {
        if (cachedKeySet == null) {
            cachedKeySet = createKeySet();
        }
        return cachedKeySet;
    }

    @Override
    public Collection<V> values() {
        if (cachedValues == null) {
            cachedValues = createValues();
        }
        return cachedValues;
    }

    @Override
    public boolean containsKey(Object key) {
        return underlyingMap.containsKey(key);
    }

    @Override
    public boolean containsValue(Object value) {
        return underlyingMap.containsValue(value);
    }

    @Override
    public int size() {
        return underlyingMap.size();
    }

    @Override
    public boolean isEmpty() {
        return underlyingMap.isEmpty();
    }

    @Override
    public V get(Object key) {
        return underlyingMap.get(key);
    }

    @Override
    @SuppressWarnings("unchecked")
    public V getOrDefault(Object key, V defaultValue) {
        return ((Map<K, V>) underlyingMap).getOrDefault(key, defaultValue);
    }

    @Override
    public void forEach(BiConsumer<? super K, ? super V> action) {
        underlyingMap.forEach(action);
    }

    @Override
    public void putAll(Map<? extends K, ? extends V> m) {
        throw new UnsupportedOperationException();
    }

    @Override
    public V remove(Object key) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean remove(Object key, Object value) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void clear() {
        throw new UnsupportedOperationException();
    }

    @Override
    public V putIfAbsent(K key, V value) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean replace(K key, V oldValue, V newValue) {
        throw new UnsupportedOperationException();
    }

    @Override
    public V replace(K key, V value) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void replaceAll(BiFunction<? super K, ? super V, ? extends V> function) {
        throw new UnsupportedOperationException();
    }

    @Override
    public V computeIfAbsent(K key, Function<? super K, ? extends V> mappingFunction) {
        throw new UnsupportedOperationException();
    }

    @Override
    public V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        throw new UnsupportedOperationException();
    }

    @Override
    public V compute(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        throw new UnsupportedOperationException();
    }

    @Override
    public V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean equals(Object o) {
        return o == this || underlyingMap.equals(o);
    }

    @Override
    public int hashCode() {
        return underlyingMap.hashCode();
    }

    @Override
    public String toString() {
        return underlyingMap.toString();
    }
}
