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
 *  Changed by the brolgac project: renamed from TeaVM's TCheckedMap to java.util.CheckedMap,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

class CheckedMap<K, V> implements Map<K, V> {
    private Map<K, V> innerMap;
    private Class<K> keyType;
    private Class<V> valueType;

    public CheckedMap(Map<K, V> innerMap, Class<K> keyType, Class<V> valueType) {
        this.innerMap = innerMap;
        this.keyType = keyType;
        this.valueType = valueType;
    }

    @Override
    public int size() {
        return innerMap.size();
    }

    @Override
    public boolean isEmpty() {
        return innerMap.isEmpty();
    }

    @Override
    public boolean containsKey(Object key) {
        return innerMap.containsKey(key);
    }

    @Override
    public boolean containsValue(Object value) {
        return innerMap.containsValue(value);
    }

    @Override
    public V get(Object key) {
        return innerMap.get(key);
    }

    @Override
    public V put(K key, V value) {
        return innerMap.put(checkKey(key), checkValue(value));
    }

    @Override
    public V remove(Object key) {
        return innerMap.remove(key);
    }

    @Override
    public boolean remove(Object key, Object value) {
        return innerMap.remove(key, value);
    }

    @Override
    public void putAll(Map<? extends K, ? extends V> m) {
        // Every entry is checked before the first is added, in the order m gives them.
        List<Entry<K, V>> checked = new ArrayList<>(m.size());
        for (Entry<? extends K, ? extends V> entry : m.entrySet()) {
            checked.add(new AbstractMap.SimpleImmutableEntry<>(checkKey(entry.getKey()), checkValue(entry.getValue())));
        }
        for (Entry<K, V> entry : checked) {
            innerMap.put(entry.getKey(), entry.getValue());
        }
    }

    @Override
    public void clear() {
        innerMap.clear();
    }

    @Override
    public Set<K> keySet() {
        return new CheckedSet<>(innerMap.keySet(), keyType);
    }

    @Override
    public Collection<V> values() {
        return new CheckedCollection<>(innerMap.values(), valueType);
    }

    @Override
    public Set<Map.Entry<K, V>> entrySet() {
        return new CheckedEntrySet();
    }

    /** The inner map's entry set, whose entries type-check the values given to setValue. */
    private final class CheckedEntrySet extends AbstractSet<Map.Entry<K, V>> {
        private final Set<Map.Entry<K, V>> inner = innerMap.entrySet();

        @Override
        public int size() {
            return inner.size();
        }

        @Override
        public boolean contains(Object o) {
            return inner.contains(o);
        }

        @Override
        public boolean remove(Object o) {
            return inner.remove(o);
        }

        @Override
        public void clear() {
            inner.clear();
        }

        @Override
        public Iterator<Map.Entry<K, V>> iterator() {
            Iterator<Map.Entry<K, V>> it = inner.iterator();
            return new Iterator<>() {
                @Override
                public boolean hasNext() {
                    return it.hasNext();
                }

                @Override
                public Map.Entry<K, V> next() {
                    return new CheckedEntry(it.next());
                }

                @Override
                public void remove() {
                    it.remove();
                }
            };
        }
    }

    private final class CheckedEntry implements Map.Entry<K, V> {
        private final Map.Entry<K, V> entry;

        CheckedEntry(Map.Entry<K, V> entry) {
            this.entry = entry;
        }

        @Override
        public K getKey() {
            return entry.getKey();
        }

        @Override
        public V getValue() {
            return entry.getValue();
        }

        @Override
        public V setValue(V value) {
            return entry.setValue(checkValue(value));
        }

        @Override
        public boolean equals(Object o) {
            return entry.equals(o);
        }

        @Override
        public int hashCode() {
            return entry.hashCode();
        }

        @Override
        public String toString() {
            return entry.toString();
        }
    }

    @Override
    public boolean equals(Object o) {
        return o == this || innerMap.equals(o);
    }

    @Override
    public int hashCode() {
        return innerMap.hashCode();
    }

    @Override
    public String toString() {
        return innerMap.toString();
    }

    private K checkKey(Object key) {
        try {
            return keyType.cast(key);
        } catch (ClassCastException e) {
            throw new ClassCastException("Attempt to insert " + key.getClass()
                    + " key into map with key type " + keyType);
        }
    }

    private V checkValue(Object value) {
        try {
            return valueType.cast(value);
        } catch (ClassCastException e) {
            throw new ClassCastException("Attempt to insert " + value.getClass()
                    + " value into map with value type " + valueType);
        }
    }
}
