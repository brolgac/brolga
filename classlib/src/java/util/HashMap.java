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
 *  Changed by the brolgac project: renamed from TeaVM's THashMap to java.util.HashMap,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.util.Arrays;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import java.io.Serializable;

/**
 * Iterates in OpenJDK's order: bucket by bucket, and within a bucket in link order. {@code put}
 * links a new entry at the tail of its bucket, while {@code computeIfAbsent}, {@code compute} and
 * {@code merge} link it at the head. Capacities and growth points follow OpenJDK.
 *
 * <p>OpenJDK turns a bucket of nine or more entries into a tree once the table has 64 buckets,
 * which changes the order within that bucket. This class keeps such buckets as lists.
 */
public class HashMap<K, V> extends AbstractMap<K, V> implements Map<K, V>, Cloneable, Serializable {
    transient int elementCount;
    transient HashEntry<K, V>[] elementData;
    transient int modCount;
    private static final int DEFAULT_SIZE = 16;
    private static final float DEFAULT_LOAD_FACTOR = 0.75f;
    final float loadFactor;
    int threshold;

    // The table of a map that has never held an entry. Its one bucket stays empty.
    private static final HashEntry<?, ?>[] NO_TABLE = new HashEntry<?, ?>[1];

    // The capacity of the first table, or 0 for the default.
    private int firstCapacity;

    private transient Set<Map.Entry<K, V>> cachedEntrySet;

    // OpenJDK first grows a table smaller than LONG_BUCKET_TABLE when a bucket gets this long.
    private static final int LONG_BUCKET = 8;
    private static final int LONG_BUCKET_TABLE = 64;

    static class HashEntry<K, V> extends MapEntry<K, V> {
        final int origKeyHash;

        HashEntry<K, V> next;

        HashEntry(K theKey, int hash) {
            super(theKey, null);
            this.origKeyHash = hash;
        }

        HashEntry(K theKey, V theValue) {
            super(theKey, theValue);
            origKeyHash = hashOf(theKey);
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object clone() {
            HashEntry<K, V> entry = (HashEntry<K, V>) super.clone();
            if (next != null) {
                entry.next = (HashEntry<K, V>) next.clone();
            }
            return entry;
        }
    }

    private static class AbstractMapIterator<K, V>  {
        private int position;
        int expectedModCount;
        HashEntry<K, V> futureEntry;
        HashEntry<K, V> currentEntry;

        final HashMap<K, V> associatedMap;

        AbstractMapIterator(HashMap<K, V> hm) {
            associatedMap = hm;
            expectedModCount = hm.modCount;
            futureEntry = nextBucketHead();
        }

        public boolean hasNext() {
            return futureEntry != null;
        }

        private HashEntry<K, V> nextBucketHead() {
            HashEntry<K, V>[] data = associatedMap.elementData;
            while (position < data.length) {
                HashEntry<K, V> head = data[position++];
                if (head != null) {
                    return head;
                }
            }
            return null;
        }

        final void checkConcurrentMod() throws ConcurrentModificationException {
            if (expectedModCount != associatedMap.modCount) {
                throw new ConcurrentModificationException();
            }
        }

        final void makeNext() {
            checkConcurrentMod();
            if (futureEntry == null) {
                throw new NoSuchElementException();
            }
            currentEntry = futureEntry;
            futureEntry = currentEntry.next != null ? currentEntry.next : nextBucketHead();
        }

        public final void remove() {
            if (currentEntry == null) {
                throw new IllegalStateException();
            }
            checkConcurrentMod();
            associatedMap.removeEntry(currentEntry);
            currentEntry = null;
            expectedModCount = associatedMap.modCount;
        }
    }


    private static class EntryIterator<K, V> extends AbstractMapIterator<K, V>
            implements Iterator<Map.Entry<K, V>> {
        EntryIterator(HashMap<K, V> map) {
            super(map);
        }

        @Override
        public Map.Entry<K, V> next() {
            makeNext();
            return currentEntry;
        }
    }

    private static class KeyIterator<K, V> extends AbstractMapIterator<K, V> implements Iterator<K> {
        KeyIterator(HashMap<K, V> map) {
            super(map);
        }

        @Override
        public K next() {
            makeNext();
            return currentEntry.key;
        }
    }

    private static class ValueIterator<K, V> extends AbstractMapIterator<K, V> implements Iterator<V> {
        ValueIterator(HashMap<K, V> map) {
            super(map);
        }

        @Override
        public V next() {
            makeNext();
            return currentEntry.value;
        }
    }

    static class HashMapEntrySet<K, V> extends AbstractSet<Map.Entry<K, V>> {
        private final HashMap<K, V> associatedMap;

        public HashMapEntrySet(HashMap<K, V> hm) {
            associatedMap = hm;
        }

        HashMap<K, V> hashMap() {
            return associatedMap;
        }

        @Override
        public int size() {
            return associatedMap.elementCount;
        }

        @Override
        public void clear() {
            associatedMap.clear();
        }

        @Override
        public boolean remove(Object object) {
            if (object instanceof Map.Entry) {
                var oEntry = (Map.Entry<?, ?>) object;
                var entry = associatedMap.entryByKey(oEntry.getKey());
                int found = associatedMap.modCount;
                if (entry != null && Objects.equals(oEntry.getValue(), entry.getValue())) {
                    // brolgac: as in remove(key, value).
                    if (associatedMap.modCount == found) {
                        associatedMap.removeEntry(entry);
                    } else {
                        associatedMap.removeByKey(entry.key);
                    }
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean contains(Object object) {
            if (object instanceof Map.Entry) {
                Map.Entry<?, ?> oEntry = (Map.Entry<?, ?>) object;
                Map.Entry<K, V> entry = associatedMap.entryByKey(oEntry.getKey());
                return entry != null && Objects.equals(entry.getValue(), oEntry.getValue());
            }
            return false;
        }

        @Override
        public Iterator<Map.Entry<K, V>> iterator() {
            return new EntryIterator<>(associatedMap);
        }

        @Override
        public Spliterator<Map.Entry<K, V>> spliterator() {
            return new TableSpliterator<K, V, Map.Entry<K, V>>(associatedMap, entry -> entry, __jrtCharacteristics());
        }

        @Override
        public int __jrtCharacteristics() {
            return Spliterator.DISTINCT | Spliterator.SIZED;
        }

        /** forEach walks the table as the JVM's spliterator does, so a stream that cannot stop early uses it. */
        @Override
        public Stream<Map.Entry<K, V>> stream() {
            return Stream.__jrtFromTraversal(this, this::forEach);
        }

        @Override
        public void forEach(Consumer<? super Entry<K, V>> action) {
            Objects.requireNonNull(action);
            int prevModCount = associatedMap.modCount;
            for (HashEntry<K, V> head : associatedMap.elementData) {
                for (HashEntry<K, V> entry = head; entry != null; entry = entry.next) {
                    action.accept(entry);
                }
            }
            if (prevModCount != associatedMap.modCount) {
                throw new ConcurrentModificationException();
            }
        }
    }

    /**
     * A range of the table. It takes the table when first used and splits the range in half. Only
     * the whole table reports SIZED; a part reports half of what its source estimated.
     */
    private static final class TableSpliterator<K, V, T> implements Spliterator<T> {
        private final HashMap<K, V> map;
        private final Function<HashEntry<K, V>, T> element;
        private int characteristics;
        private HashEntry<K, V>[] table;
        private HashEntry<K, V> current;
        private int index;
        private int fence;
        private int estimate;
        private int expected;

        TableSpliterator(HashMap<K, V> map, Function<HashEntry<K, V>, T> element, int characteristics) {
            this.map = map;
            this.element = element;
            this.characteristics = characteristics;
        }

        private void bind() {
            if (table == null) {
                table = map.elementData;
                fence = table.length;
                estimate = map.elementCount;
                expected = map.modCount;
            }
        }

        /** The next entry of the range, or null at its end. */
        private HashEntry<K, V> next() {
            while (current == null && index < fence) {
                current = table[index++];
            }
            HashEntry<K, V> entry = current;
            if (entry != null) {
                current = entry.next;
            }
            return entry;
        }

        private void check() {
            if (map.modCount != expected) {
                throw new ConcurrentModificationException();
            }
        }

        @Override
        public boolean tryAdvance(Consumer<? super T> action) {
            Objects.requireNonNull(action);
            bind();
            HashEntry<K, V> entry = next();
            if (entry == null) {
                return false;
            }
            action.accept(element.apply(entry));
            check();
            return true;
        }

        @Override
        public void forEachRemaining(Consumer<? super T> action) {
            Objects.requireNonNull(action);
            bind();
            for (HashEntry<K, V> entry = next(); entry != null; entry = next()) {
                action.accept(element.apply(entry));
            }
            check();
        }

        @Override
        public Spliterator<T> trySplit() {
            bind();
            int mid = (index + fence) >>> 1;
            if (index >= mid || current != null) {
                return null;
            }
            estimate >>>= 1;
            characteristics &= ~Spliterator.SIZED;
            TableSpliterator<K, V, T> part = new TableSpliterator<>(map, element, characteristics);
            part.table = table;
            part.index = index;
            part.fence = mid;
            part.estimate = estimate;
            part.expected = expected;
            index = mid;
            return part;
        }

        @Override
        public long estimateSize() {
            bind();
            return estimate;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    HashEntry<K, V>[] newElementArray(int s) {
        return new HashEntry[s];
    }

    @SuppressWarnings("unchecked")
    public HashMap() {
        loadFactor = DEFAULT_LOAD_FACTOR;
        elementData = (HashEntry<K, V>[]) NO_TABLE;
    }

    public HashMap(int capacity) {
        this(capacity, DEFAULT_LOAD_FACTOR);
    }

    private static int calculateCapacity(int x) {
        if (x >= 1 << 30) {
            return 1 << 30;
        }
        if (x == 0) {
            return 1;
        }
        x = x - 1;
        x |= x >> 1;
        x |= x >> 2;
        x |= x >> 4;
        x |= x >> 8;
        x |= x >> 16;
        return x + 1;
    }

    /**
     * Constructs a new {@code HashMap} instance with the specified capacity and
     * load factor.
     *
     * @param capacity
     *            the initial capacity of this hash map.
     * @param loadFactor
     *            the initial load factor.
     * @throws IllegalArgumentException
     *                when the capacity is less than zero or the load factor is
     *                less or equal to zero.
     */
    @SuppressWarnings("unchecked")
    public HashMap(int capacity, float loadFactor) {
        if (capacity < 0) {
            throw new IllegalArgumentException("Illegal initial capacity: " + capacity);
        }
        if (!(loadFactor > 0)) {
            throw new IllegalArgumentException("Illegal load factor: " + loadFactor);
        }
        firstCapacity = calculateCapacity(capacity);
        elementData = (HashEntry<K, V>[]) NO_TABLE;
        this.loadFactor = loadFactor;
    }

    @SuppressWarnings("this-escape")
    public HashMap(Map<? extends K, ? extends V> map) {
        this();
        putAllImpl(map);
    }

    @Override
    public void clear() {
        modCount++;
        if (elementCount > 0) {
            elementCount = 0;
            Arrays.fill(elementData, null);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object clone() {
        try {
            HashMap<K, V> map = (HashMap<K, V>) super.clone();
            map.elementCount = 0;
            map.elementData = (HashEntry<K, V>[]) NO_TABLE;
            map.firstCapacity = 0;
            map.threshold = 0;
            map.modCount = 0;
            map.cachedKeySet = null;
            map.cachedValues = null;
            map.cachedEntrySet = null;
            map.putAllImpl(this);
            return map;
        } catch (CloneNotSupportedException e) {
            throw new InternalError(e);
        }
    }

    // The table of a map that has never held an entry is created on first insertion.
    private void ensureTable() {
        if (elementData == NO_TABLE) {
            elementData = newElementArray(firstCapacity == 0 ? DEFAULT_SIZE : firstCapacity);
            computeThreshold();
        }
    }

    private void computeThreshold() {
        threshold = (int) (elementData.length * loadFactor);
    }

    static int hashOf(Object key) {
        if (key == null) {
            return 0;
        }
        int h = key.hashCode();
        return h ^ (h >>> 16);
    }

    @Override
    public boolean containsKey(Object key) {
        HashEntry<K, V> m = entryByKey(key);
        return m != null;
    }

    @Override
    public boolean containsValue(Object value) {
        if (value != null) {
            for (int i = 0; i < elementData.length; i++) {
                HashEntry<K, V> entry = elementData[i];
                while (entry != null) {
                    if (value.equals(entry.value)) {
                        return true;
                    }
                    entry = entry.next;
                }
            }
        } else {
            for (int i = 0; i < elementData.length; i++) {
                HashEntry<K, V> entry = elementData[i];
                while (entry != null) {
                    if (entry.value == null) {
                        return true;
                    }
                    entry = entry.next;
                }
            }
        }
        return false;
    }

    @Override
    public Set<Map.Entry<K, V>> entrySet() {
        if (cachedEntrySet == null) {
            cachedEntrySet = new HashMapEntrySet<>(this);
        }
        return cachedEntrySet;
    }

    @Override
    public V get(Object key) {
        HashEntry<K, V> m = entryByKey(key);
        if (m != null) {
            return m.value;
        }
        return null;
    }

    @Override
    public V getOrDefault(Object key, V defaultValue) {
        HashEntry<K, V> m = entryByKey(key);
        return m != null ? m.value : defaultValue;
    }

    final HashEntry<K, V> entryByKey(Object key) {
        HashEntry<K, V> m;
        if (key == null) {
            m = findNullKeyEntry();
        } else {
            int hash = hashOf(key);
            int index = hash & (elementData.length - 1);
            m = findNonNullKeyEntry(key, index, hash);
        }
        return m;
    }

    final HashEntry<K, V> findNonNullKeyEntry(Object key, int index, int keyHash) {
        HashEntry<K, V> m = elementData[index];
        while (m != null && (m.origKeyHash != keyHash || !areEqualKeys(key, m.key))) {
            m = m.next;
        }
        return m;
    }

    final HashEntry<K, V> findNullKeyEntry() {
        HashEntry<K, V> m = elementData[0];
        while (m != null && m.key != null) {
            m = m.next;
        }
        return m;
    }

    @Override
    public boolean isEmpty() {
        return elementCount == 0;
    }

    @Override
    public Set<K> keySet() {
        if (cachedKeySet == null) {
            cachedKeySet = new AbstractSet<K>() {
                @Override public boolean contains(Object object) {
                    return containsKey(object);
                }
                @Override public int size() {
                    return HashMap.this.size();
                }
                @Override public void clear() {
                    HashMap.this.clear();
                }
                @Override public boolean remove(Object key) {
                    HashEntry<K, V> entry = HashMap.this.removeByKey(key);
                    return entry != null;
                }
                @Override public Iterator<K> iterator() {
                    return new KeyIterator<>(HashMap.this);
                }
                @Override public Spliterator<K> spliterator() {
                    return new TableSpliterator<K, V, K>(HashMap.this, entry -> entry.key, __jrtCharacteristics());
                }
                @Override public int __jrtCharacteristics() {
                    return Spliterator.DISTINCT | Spliterator.SIZED;
                }
                /** forEach walks the table as the JVM's spliterator does, so a stream that cannot stop early uses it. */
                @Override public Stream<K> stream() {
                    return Stream.__jrtFromTraversal(this, this::forEach);
                }
                @Override public void forEach(Consumer<? super K> action) {
                    Objects.requireNonNull(action);
                    int prevModCount = modCount;
                    for (HashEntry<K, V> head : elementData) {
                        for (HashEntry<K, V> entry = head; entry != null; entry = entry.next) {
                            action.accept(entry.key);
                        }
                    }
                    if (prevModCount != modCount) {
                        throw new ConcurrentModificationException();
                    }
                }
            };
        }
        return cachedKeySet;
    }

    @Override
    public V put(K key, V value) {
        int oldSize = elementCount;
        V result = putImpl(key, value, false);
        if (elementCount > oldSize) {
            entryAdded();
        }
        return result;
    }

    @Override
    public V putIfAbsent(K key, V value) {
        int oldSize = elementCount;
        V result = putImpl(key, value, true);
        if (elementCount > oldSize) {
            entryAdded();
        }
        return result;
    }

    final V putImpl(K key, V value, boolean ifAbsent) {
        int hash = hashOf(key);
        int index = hash & (elementData.length - 1);
        HashEntry<K, V> last = null;
        int length = 0;
        for (HashEntry<K, V> entry = elementData[index]; entry != null; entry = entry.next) {
            if (entry.origKeyHash == hash && (entry.key == key || key != null && key.equals(entry.key))) {
                V result = entry.value;
                if (!ifAbsent || result == null) {
                    entry.value = value;
                }
                entryUsed(entry);
                return result;
            }
            last = entry;
            length++;
        }
        if (elementData == NO_TABLE) {
            ensureTable();
            index = hash & (elementData.length - 1);
        }
        HashEntry<K, V> entry = newEntry(key, hash);
        entry.value = value;
        if (last == null) {
            elementData[index] = entry;
        } else {
            last.next = entry;
        }
        growIfBucketLong(length, LONG_BUCKET);
        modCount++;
        if (++elementCount > threshold) {
            rehash();
        }
        return null;
    }

    /** Creates the entry for a new key. LinkedHashMap also chains it into its order. */
    HashEntry<K, V> newEntry(K key, int hash) {
        return new HashEntry<>(key, hash);
    }

    /** Called when a lookup or update uses an existing entry. LinkedHashMap may move it. */
    void entryUsed(HashEntry<K, V> entry) {
    }

    /**
     * Called after a public operation adds an entry, but not while a constructor or clone copies
     * entries in. LinkedHashMap offers its eldest entry for removal here.
     */
    void entryAdded() {
    }

    /** Called after an entry leaves its bucket. LinkedHashMap unchains it from its order. */
    void entryRemoved(HashEntry<K, V> entry) {
    }

    private void growIfBucketLong(int length, int limit) {
        if (length >= limit && elementData.length < LONG_BUCKET_TABLE) {
            rehash();
        }
    }

    // Compute-style insertions create or grow the table before they look for the key.
    private void prepareForCompute() {
        if (elementData == NO_TABLE) {
            ensureTable();
        } else if (elementCount > threshold) {
            rehash();
        }
    }

    // Links a new entry at the head of its bucket for a compute-style insertion.
    private void linkFirst(K key, int hash, V value, int length) {
        int index = hash & (elementData.length - 1);
        HashEntry<K, V> entry = newEntry(key, hash);
        entry.value = value;
        entry.next = elementData[index];
        elementData[index] = entry;
        growIfBucketLong(length, LONG_BUCKET - 1);
    }

    @Override
    public V computeIfAbsent(K key, Function<? super K, ? extends V> mappingFunction) {
        Objects.requireNonNull(mappingFunction);
        int hash = hashOf(key);
        prepareForCompute();
        int length = 0;
        HashEntry<K, V> entry = elementData[hash & (elementData.length - 1)];
        while (entry != null && !(entry.origKeyHash == hash && Objects.equals(key, entry.key))) {
            entry = entry.next;
            length++;
        }
        if (entry != null && entry.value != null) {
            entryUsed(entry);
            return entry.value;
        }
        int expectedModCount = modCount;
        V value = mappingFunction.apply(key);
        if (modCount != expectedModCount) {
            throw new ConcurrentModificationException();
        }
        if (value == null) {
            return null;
        }
        if (entry != null) {
            entry.value = value;
            entryUsed(entry);
            return value;
        }
        linkFirst(key, hash, value, length);
        modCount++;
        elementCount++;
        entryAdded();
        return value;
    }

    @Override
    public V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        Objects.requireNonNull(remappingFunction);
        HashEntry<K, V> entry = entryByKey(key);
        if (entry == null || entry.value == null) {
            return null;
        }
        int expectedModCount = modCount;
        V value = remappingFunction.apply(key, entry.value);
        if (modCount != expectedModCount) {
            throw new ConcurrentModificationException();
        }
        if (value == null) {
            removeEntry(entry);
        } else {
            entry.value = value;
            entryUsed(entry);
        }
        return value;
    }

    @Override
    public V compute(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        Objects.requireNonNull(remappingFunction);
        int hash = hashOf(key);
        prepareForCompute();
        int length = 0;
        HashEntry<K, V> entry = elementData[hash & (elementData.length - 1)];
        while (entry != null && !(entry.origKeyHash == hash && Objects.equals(key, entry.key))) {
            entry = entry.next;
            length++;
        }
        int expectedModCount = modCount;
        V value = remappingFunction.apply(key, entry == null ? null : entry.value);
        if (modCount != expectedModCount) {
            throw new ConcurrentModificationException();
        }
        if (entry != null) {
            if (value == null) {
                removeEntry(entry);
            } else {
                entry.value = value;
                entryUsed(entry);
            }
        } else if (value != null) {
            linkFirst(key, hash, value, length);
            modCount++;
            elementCount++;
            entryAdded();
        }
        return value;
    }

    @Override
    public V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
        Objects.requireNonNull(value);
        Objects.requireNonNull(remappingFunction);
        int hash = hashOf(key);
        prepareForCompute();
        int length = 0;
        HashEntry<K, V> entry = elementData[hash & (elementData.length - 1)];
        while (entry != null && !(entry.origKeyHash == hash && Objects.equals(key, entry.key))) {
            entry = entry.next;
            length++;
        }
        if (entry == null) {
            linkFirst(key, hash, value, length);
            modCount++;
            elementCount++;
            entryAdded();
            return value;
        }
        V result = value;
        if (entry.value != null) {
            int expectedModCount = modCount;
            result = remappingFunction.apply(entry.value, value);
            if (modCount != expectedModCount) {
                throw new ConcurrentModificationException();
            }
        }
        if (result == null) {
            removeEntry(entry);
        } else {
            entry.value = result;
            entryUsed(entry);
        }
        return result;
    }

    @Override
    public boolean replace(K key, V oldValue, V newValue) {
        HashEntry<K, V> entry = entryByKey(key);
        if (entry == null || !Objects.equals(entry.value, oldValue)) {
            return false;
        }
        entry.value = newValue;
        entryUsed(entry);
        return true;
    }

    @Override
    public V replace(K key, V value) {
        HashEntry<K, V> entry = entryByKey(key);
        if (entry == null) {
            return null;
        }
        V result = entry.value;
        entry.value = value;
        entryUsed(entry);
        return result;
    }

    @Override
    public boolean remove(Object key, Object value) {
        HashEntry<K, V> entry = entryByKey(key);
        int found = modCount;
        if (entry == null || !Objects.equals(value, entry.value)) {
            return false;
        }
        // brolgac: the comparison runs the caller's code, which may have removed the entry. A map
        // that changed since the lookup is searched again.
        if (modCount == found) {
            removeEntry(entry);
        } else {
            removeByKey(entry.key);
        }
        return true;
    }

    @Override
    public void putAll(Map<? extends K, ? extends V> map) {
        reserve(map.size());
        for (var it = map.entrySet().iterator(); it.hasNext();) {
            Map.Entry<? extends K, ? extends V> entry = it.next();
            int oldSize = elementCount;
            putImpl(entry.getKey(), entry.getValue(), false);
            if (elementCount > oldSize) {
                entryAdded();
            }
        }
    }

    // Copies entries in for a constructor or clone, without entryAdded.
    void putAllImpl(Map<? extends K, ? extends V> map) {
        reserve(map.size());
        for (var it = map.entrySet().iterator(); it.hasNext();) {
            Map.Entry<? extends K, ? extends V> entry = it.next();
            putImpl(entry.getKey(), entry.getValue(), false);
        }
    }

    /**
     * Sizes the table for {@code count} incoming entries: a map that has never held an entry
     * picks a first capacity that holds them all, while an existing table doubles until the
     * incoming count alone fits under its threshold.
     */
    final void reserve(int count) {
        if (count == 0) {
            return;
        }
        if (elementData == NO_TABLE) {
            int needed = (int) Math.min(Math.ceil(count / loadFactor), 1 << 30);
            if (needed > firstCapacity) {
                firstCapacity = calculateCapacity(needed);
            }
        } else {
            while (count > threshold && elementData.length < 1 << 30) {
                rehash();
            }
        }
    }

    /** Doubles the table. Entries that share a bucket keep their relative order. */
    void rehash() {
        int oldLength = elementData.length;
        int length = oldLength << 1;

        HashEntry<K, V>[] newData = newElementArray(length);
        for (int i = 0; i < oldLength; i++) {
            // Prepending reverses a chain, so reverse it first.
            HashEntry<K, V> entry = reversed(elementData[i]);
            elementData[i] = null;
            while (entry != null) {
                int index = entry.origKeyHash & (length - 1);
                HashEntry<K, V> next = entry.next;
                entry.next = newData[index];
                newData[index] = entry;
                entry = next;
            }
        }
        elementData = newData;

        // From 16 buckets up OpenJDK doubles the threshold instead of recomputing it.
        int doubled = threshold << 1;
        if (oldLength >= DEFAULT_SIZE && doubled > 0) {
            threshold = doubled;
        } else {
            computeThreshold();
        }
    }

    private static <K, V> HashEntry<K, V> reversed(HashEntry<K, V> entry) {
        HashEntry<K, V> result = null;
        while (entry != null) {
            HashEntry<K, V> next = entry.next;
            entry.next = result;
            result = entry;
            entry = next;
        }
        return result;
    }

    @Override
    public V remove(Object key) {
        HashEntry<K, V> entry = removeByKey(key);
        if (entry != null) {
            return entry.value;
        }
        return null;
    }

    /** Unlinks an entry that is in the map. */
    final void removeEntry(HashEntry<K, V> entry) {
        int index = entry.origKeyHash & (elementData.length - 1);
        var m = elementData[index];
        if (m == entry) {
            elementData[index] = entry.next;
        } else {
            while (m.next != entry) {
                m = m.next;
            }
            m.next = entry.next;
        }
        modCount++;
        elementCount--;
        entryRemoved(entry);
    }

    final HashEntry<K, V> removeByKey(Object key) {
        int index = 0;
        HashEntry<K, V> entry;
        HashEntry<K, V> last = null;
        if (key != null) {
            int hash = hashOf(key);
            index = hash & (elementData.length - 1);
            entry = elementData[index];
            while (entry != null && !(entry.origKeyHash == hash && areEqualKeys(key, entry.key))) {
                last = entry;
                entry = entry.next;
            }
        } else {
            entry = elementData[0];
            while (entry != null && entry.key != null) {
                last = entry;
                entry = entry.next;
            }
        }
        if (entry == null) {
            return null;
        }
        if (last == null) {
            elementData[index] = entry.next;
        } else {
            last.next = entry.next;
        }
        modCount++;
        elementCount--;
        entryRemoved(entry);
        return entry;
    }

    @Override
    public int size() {
        return elementCount;
    }

    @Override
    public Collection<V> values() {
        if (cachedValues == null) {
            cachedValues = new AbstractCollection<V>() {
                @Override public boolean contains(Object object) {
                    return containsValue(object);
                }
                @Override public int size() {
                    return HashMap.this.size();
                }
                @Override public void clear() {
                    HashMap.this.clear();
                }
                @Override public Iterator<V> iterator() {
                    return new ValueIterator<>(HashMap.this);
                }
                @Override public Spliterator<V> spliterator() {
                    return new TableSpliterator<K, V, V>(HashMap.this, entry -> entry.value, __jrtCharacteristics());
                }
                @Override public int __jrtCharacteristics() {
                    return Spliterator.SIZED;
                }
                /** forEach walks the table as the JVM's spliterator does, so a stream that cannot stop early uses it. */
                @Override public Stream<V> stream() {
                    return Stream.__jrtFromTraversal(this, this::forEach);
                }
                @Override public void forEach(Consumer<? super V> action) {
                    Objects.requireNonNull(action);
                    int prevModCount = modCount;
                    for (HashEntry<K, V> head : elementData) {
                        for (HashEntry<K, V> entry = head; entry != null; entry = entry.next) {
                            action.accept(entry.value);
                        }
                    }
                    if (prevModCount != modCount) {
                        throw new ConcurrentModificationException();
                    }
                }
            };
        }
        return cachedValues;
    }

    @Override
    public void forEach(BiConsumer<? super K, ? super V> action) {
        Objects.requireNonNull(action);
        int prevModCount = modCount;
        for (HashEntry<K, V> head : elementData) {
            for (HashEntry<K, V> entry = head; entry != null; entry = entry.next) {
                action.accept(entry.key, entry.value);
            }
        }
        if (prevModCount != modCount) {
            throw new ConcurrentModificationException();
        }
    }

    @Override
    public void replaceAll(BiFunction<? super K, ? super V, ? extends V> function) {
        Objects.requireNonNull(function);
        int prevModCount = modCount;
        for (HashEntry<K, V> head : elementData) {
            for (HashEntry<K, V> entry = head; entry != null; entry = entry.next) {
                entry.value = function.apply(entry.key, entry.value);
            }
        }
        if (prevModCount != modCount) {
            throw new ConcurrentModificationException();
        }
    }

    static boolean areEqualKeys(Object key1, Object key2) {
        return (key1 == key2) || key1.equals(key2);
    }

    static int capacity(int size) {
        return (int) Math.ceil(size / DEFAULT_LOAD_FACTOR);
    }

    public static <K, V> HashMap<K, V> newHashMap(int size) {
        if (size < 0) {
            throw new IllegalArgumentException("Negative number of mappings: " + size);
        }
        return new HashMap<>(capacity(size));
    }
}
