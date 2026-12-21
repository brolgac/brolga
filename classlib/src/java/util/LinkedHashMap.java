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
 *  Changed by the brolgac project: renamed from TeaVM's TLinkedHashMap to java.util.LinkedHashMap,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.util.function.BiConsumer;
import java.util.function.BiFunction;

public class LinkedHashMap<K, V> extends HashMap<K, V> implements SequencedMap<K, V> {
    private boolean accessOrder;

    transient LinkedHashMapEntry<K, V> head;
    transient LinkedHashMapEntry<K, V> tail;

    public LinkedHashMap() {
        accessOrder = false;
        head = null;
    }

    public LinkedHashMap(int s) {
        super(s);
        accessOrder = false;
        head = null;
    }

    public LinkedHashMap(int s, float lf) {
        super(s, lf);
        accessOrder = false;
        head = null;
        tail = null;
    }

    public LinkedHashMap(int s, float lf, boolean order) {
        super(s, lf);
        accessOrder = order;
        head = null;
        tail = null;
    }

    @SuppressWarnings("this-escape")
    public LinkedHashMap(Map<? extends K, ? extends V> m) {
        accessOrder = false;
        head = null;
        tail = null;
        putAllImpl(m);
    }

    static final class LinkedHashMapEntry<K, V> extends HashEntry<K, V> {
        LinkedHashMapEntry<K, V> chainForward;
        LinkedHashMapEntry<K, V> chainBackward;

        LinkedHashMapEntry(K theKey, V theValue) {
            super(theKey, theValue);
            chainForward = null;
            chainBackward = null;
        }

        LinkedHashMapEntry(K theKey, int hash) {
            super(theKey, hash);
            chainForward = null;
            chainBackward = null;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object clone() {
            LinkedHashMapEntry<K, V> entry = (LinkedHashMapEntry<K, V>) super.clone();
            entry.chainBackward = chainBackward;
            entry.chainForward = chainForward;
            LinkedHashMapEntry<K, V> lnext = (LinkedHashMapEntry<K, V>) entry.next;
            if (lnext != null) {
                entry.next = (LinkedHashMapEntry<K, V>) lnext.clone();
            }
            return entry;
        }
    }

    @Override
    public boolean containsValue(Object value) {
        LinkedHashMapEntry<K, V> entry = head;
        if (null == value) {
            while (null != entry) {
                if (null == entry.value) {
                    return true;
                }
                entry = entry.chainForward;
            }
        } else {
            while (null != entry) {
                if (value.equals(entry.value)) {
                    return true;
                }
                entry = entry.chainForward;
            }
        }
        return false;
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    HashEntry<K, V>[] newElementArray(int s) {
        return new LinkedHashMapEntry[s];
    }

    @Override
    public V getOrDefault(Object key, V defaultValue) {
        HashEntry<K, V> entry = entryByKey(key);
        if (entry == null) {
            return defaultValue;
        }
        entryUsed(entry);
        return entry.value;
    }

    @Override
    public V get(Object key) {
        return getOrDefault(key, null);
    }

    @Override
    HashEntry<K, V> newEntry(K key, int hash) {
        // A clone starts with the original's chain ends, which an empty map cannot have.
        if (elementCount == 0) {
            head = null;
            tail = null;
        }
        var entry = new LinkedHashMapEntry<K, V>(key, hash);
        if (tail != null) {
            tail.chainForward = entry;
        } else {
            head = entry;
        }
        entry.chainBackward = tail;
        tail = entry;
        return entry;
    }

    /** In access order, moving an entry to the end is a structural modification, as documented. */
    @Override
    void entryUsed(HashEntry<K, V> entry) {
        if (accessOrder && entry != tail) {
            linkEntry((LinkedHashMapEntry<K, V>) entry, false);
            modCount++;
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    void entryRemoved(HashEntry<K, V> entry) {
        unlinkEntry((LinkedHashMapEntry<K, V>) entry);
    }

    @Override
    void entryAdded() {
        if (removeEldestEntry(head)) {
            removeEntry(head);
        }
    }

    private void linkEntry(LinkedHashMapEntry<K, V> entry, boolean first) {
        if (first) {
            var p = entry.chainBackward;
            if (p == null) {
                return;
            }
            var n = entry.chainForward;
            if (n != null) {
                n.chainBackward = p;
            } else {
                tail = p;
            }
            p.chainForward = n;
            if (head != null) {
                head.chainBackward = entry;
            }
            entry.chainForward = head;
            entry.chainBackward = null;
            head = entry;
        } else {
            var n = entry.chainForward;
            if (n == null) {
                return;
            }
            var p = entry.chainBackward;
            if (p != null) {
                p.chainForward = n;
            } else {
                head = n;
            }
            n.chainBackward = p;
            if (tail != null) {
                tail.chainForward = entry;
            }
            entry.chainBackward = tail;
            entry.chainForward = null;
            tail = entry;
        }
    }

    @Override
    public Set<Entry<K, V>> entrySet() {
        return new LinkedHashMapEntrySet<>(this, false);
    }

    @Override
    public Set<K> keySet() {
        return sequencedKeySet();
    }

    @Override
    @SuppressWarnings("unchecked")
    public SequencedSet<K> sequencedKeySet() {
        if (cachedKeySet == null) {
            cachedKeySet = new LinkedHashMapKeySet<>(this, false);
        }
        return (SequencedSet<K>) cachedKeySet;
    }

    @Override
    public Collection<V> values() {
        return sequencedValues();
    }

    @Override
    @SuppressWarnings("unchecked")
    public SequencedCollection<V> sequencedValues() {
        if (cachedValues == null) {
            cachedValues = new LinkedHashMapValues<>(this, false);
        }
        return (SequencedCollection<V>) cachedValues;
    }

    @Override
    public SequencedSet<Entry<K, V>> sequencedEntrySet() {
        return new LinkedHashMapEntrySet<>(this, false);
    }

    private void unlinkEntry(LinkedHashMapEntry<K, V> entry) {
        var p = entry.chainBackward;
        var n = entry.chainForward;
        if (p != null) {
            p.chainForward = n;
            if (n != null) {
                n.chainBackward = p;
            } else {
                tail = p;
            }
        } else {
            head = n;
            if (n != null) {
                n.chainBackward = null;
            } else {
                tail = null;
            }
        }
    }

    @Override
    public void forEach(BiConsumer<? super K, ? super V> action) {
        Objects.requireNonNull(action);
        int prevModCount = modCount;
        for (var entry = head; entry != null; entry = entry.chainForward) {
            action.accept(entry.key, entry.value);
        }
        if (modCount != prevModCount) {
            throw new ConcurrentModificationException();
        }
    }

    protected boolean removeEldestEntry(@SuppressWarnings("unused") Entry<K, V> eldest) {
        return false;
    }

    @Override
    public void clear() {
        super.clear();
        head = null;
        tail = null;
    }

    @Override
    public void replaceAll(BiFunction<? super K, ? super V, ? extends V> function) {
        Objects.requireNonNull(function);
        int prevModCount = modCount;
        for (var entry = head; entry != null; entry = entry.chainForward) {
            entry.value = function.apply(entry.key, entry.value);
        }
        if (modCount != prevModCount) {
            throw new ConcurrentModificationException();
        }
    }

    @Override
    public V putFirst(K k, V v) {
        return putAtEnd(k, v, true);
    }

    @Override
    public V putLast(K k, V v) {
        return putAtEnd(k, v, false);
    }

    // Puts the mapping, then moves its entry to the requested end before offering the eldest.
    @SuppressWarnings("unchecked")
    private V putAtEnd(K k, V v, boolean first) {
        var oldSize = size();
        // brolgac: only the requested end decides the position, so access order stands aside.
        var reorder = accessOrder;
        accessOrder = false;
        V existing;
        try {
            existing = putImpl(k, v, false);
        } finally {
            accessOrder = reorder;
        }
        var entry = (LinkedHashMapEntry<K, V>) entryByKey(k);
        // brolgac: moving an entry is a structural modification.
        if (entry != (first ? head : tail)) {
            linkEntry(entry, first);
            modCount++;
        }
        if (size() > oldSize) {
            entryAdded();
        }
        return existing;
    }

    @Override
    public SequencedMap<K, V> reversed() {
        return new ReversedLinkedHashMap<>(this);
    }

    public static <K, V> LinkedHashMap<K, V> newLinkedHashMap(int size) {
        if (size < 0) {
            throw new IllegalArgumentException("Negative number of mappings: " + size);
        }
        return new LinkedHashMap<>(HashMap.capacity(size));
    }

    static <T> T checkNotNull(T node) {
        if (node == null) {
            throw new NoSuchElementException();
        }
        return node;
    }
}
