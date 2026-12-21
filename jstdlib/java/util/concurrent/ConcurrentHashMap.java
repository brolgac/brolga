package java.util.concurrent;

import java.io.Serializable;
import java.util.AbstractCollection;
import java.util.ArrayList;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Arrays;
import java.util.Collection;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.DoubleBinaryOperator;
import java.util.function.Function;
import java.util.function.IntBinaryOperator;
import java.util.function.LongBinaryOperator;
import java.util.function.ToDoubleBiFunction;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntBiFunction;
import java.util.function.ToIntFunction;
import java.util.function.ToLongBiFunction;
import java.util.function.ToLongFunction;
import java.util.concurrent.locks.LockSupport;
import brolga.internal.Threads;

/**
 * A chained hash table that iterates in insertion order. Threads take turns and switch only inside
 * a callback such as a key's {@code equals} or a compute function, so each operation is atomic
 * between its callbacks. In a program whose threads run as tasks, a lookup or the search before a
 * write starts again when the map changed during its callbacks, a write to a key another thread
 * is computing waits for that computation to end, and so does {@code clear}.
 *
 * <p>Every node sits in two lists: its bin's chain, for lookup, and one list of all nodes in
 * insertion order, for iteration. Growth relinks the chains and leaves the order list alone, so
 * iteration order depends only on the sequence of operations, never on hash codes or table size.
 * Replacing a value keeps a key's place; removing a key and putting it again moves it to the end.
 *
 * <p>Iterators never throw {@code ConcurrentModificationException}. Each finds its next node ahead
 * of time and visits only nodes inserted before it was created, so it always ends and sees each
 * key at most once, even when the loop removes and puts keys again. A removed node keeps its link
 * to the node after it, so an iterator holding one walks on to the next node still present. The bulk {@code forEach}, {@code search} and {@code reduce}
 * methods run sequentially in iteration order whatever the parallelism threshold.
 *
 * <p>A compute function may change other keys, but calling a method that writes the key it is
 * computing throws {@code IllegalStateException("Recursive update")}, because the outer call could
 * no longer apply its result atomically.
 */
public class ConcurrentHashMap<K, V> extends AbstractMap<K, V> implements ConcurrentMap<K, V>, Serializable {
    private static final int DEFAULT_LENGTH = 16;
    private static final int MAX_LENGTH = 1 << 30;
    private static final float DEFAULT_LOAD_FACTOR = 0.75f;

    private static final int VIEW_CHARACTERISTICS = Spliterator.CONCURRENT | Spliterator.NONNULL;

    /** A mapping. Bulk operations pass nodes as entries; their {@code setValue} is unsupported. */
    static final class Node<K, V> implements Map.Entry<K, V> {
        // Fields fill 48 bytes, so a node takes the 64-byte size class.
        final int hash;

        // Position among all insertions into the map, compared modulo 2^32.
        final int serial;

        final K key;
        V value;

        // Next node in the same bin.
        Node<K, V> next;

        // Neighbours in insertion order. A removed node keeps its after link and points before at
        // itself.
        Node<K, V> before;
        Node<K, V> after;

        Node(int hash, K key, V value, int serial) {
            this.hash = hash;
            this.key = key;
            this.value = value;
            this.serial = serial;
        }

        @Override
        public K getKey() {
            return key;
        }

        @Override
        public V getValue() {
            return value;
        }

        @Override
        public V setValue(V newValue) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean equals(Object o) {
            return sameMapping(key, value, o);
        }

        @Override
        public int hashCode() {
            return key.hashCode() ^ value.hashCode();
        }

        @Override
        public String toString() {
            return key + "=" + value;
        }
    }

    /** An entry's equality. The other entry's key and value are asked about this one's. */
    private static boolean sameMapping(Object key, Object value, Object o) {
        if (!(o instanceof Map.Entry<?, ?> e)) {
            return false;
        }
        Object k = e.getKey();
        if (k == null) {
            return false;
        }
        Object v = e.getValue();
        return v != null && (k == key || k.equals(key)) && (v == value || v.equals(value));
    }

    /**
     * A key whose compute function, or whose value's {@code equals} in a conditional write, is
     * running. Another thread's write to the key waits for it to end. Its own thread's write throws
     * "Recursive update", unless it only {@code guard}s a conditional write.
     */
    private static final class Computation {
        final int hash;
        final Object key;
        final Thread owner;
        final boolean guard;
        Computation next;
        boolean done;
        /** The threads waiting for it to end; only a cooperative program has any. */
        ArrayList<Thread> waiters;

        Computation(int hash, Object key, Thread owner, boolean guard) {
            this.hash = hash;
            this.key = key;
            this.owner = owner;
            this.guard = guard;
        }
    }

    private Node<K, V>[] bins;
    private final int firstLength;
    private Node<K, V> head;
    private Node<K, V> tail;
    private int size;
    private int insertions;
    private Computation computations;
    /** Counts insertions, removals, clears and computations begun or ended, in a cooperative program. */
    private int changes;

    private KeySetView<K, V> keySet;
    private Collection<V> values;
    private Set<Map.Entry<K, V>> entrySet;

    public ConcurrentHashMap() {
        firstLength = DEFAULT_LENGTH;
    }

    public ConcurrentHashMap(int initialCapacity) {
        this(initialCapacity, DEFAULT_LOAD_FACTOR, 1);
    }

    public ConcurrentHashMap(Map<? extends K, ? extends V> m) {
        firstLength = lengthFor(m.size());
        putEach(m);
    }

    public ConcurrentHashMap(int initialCapacity, float loadFactor) {
        this(initialCapacity, loadFactor, 1);
    }

    public ConcurrentHashMap(int initialCapacity, float loadFactor, int concurrencyLevel) {
        if (initialCapacity < 0 || !(loadFactor > 0) || concurrencyLevel <= 0) {
            throw new IllegalArgumentException();
        }
        firstLength = lengthFor(Math.max(initialCapacity, concurrencyLevel));
    }

    /** The smallest power of two that holds {@code capacity} keys without growing. */
    private static int lengthFor(int capacity) {
        int length = DEFAULT_LENGTH;
        while (threshold(length) < capacity && length < MAX_LENGTH) {
            length <<= 1;
        }
        return length;
    }

    private static int threshold(int length) {
        return length - (length >>> 2);
    }

    private static int spread(int h) {
        return h ^ (h >>> 16);
    }

    private Node<K, V> find(Object key, int hash) {
        Node<K, V>[] b = bins;
        if (b == null) {
            return null;
        }
        for (Node<K, V> p = b[hash & (b.length - 1)]; p != null; p = p.next) {
            if (p.hash == hash && (p.key == key || key.equals(p.key))) {
                return p;
            }
        }
        return null;
    }

    /**
     * Throws "Recursive update" for a computation of the key, in a program with one thread. Kept
     * out of {@link #findForWrite}, which then inlines.
     */
    private void checkNotComputing(Object key, int hash) {
        for (Computation c = computations; c != null; c = c.next) {
            if (c.hash == hash && (c.key == key || key.equals(c.key))) {
                throw new IllegalStateException("Recursive update");
            }
        }
    }

    /** Finds a key's node for a read; in a cooperative program, as the map stands after the callbacks. */
    private Node<K, V> read(Object key) {
        int hash = spread(key.hashCode());
        if (!Threads.cooperative()) {
            return find(key, hash);
        }
        while (true) {
            int seen = changes;
            Node<K, V> p = find(key, hash);
            if (seen == changes) {
                return p;
            }
        }
    }

    private void changed() {
        if (Threads.cooperative()) {
            changes++;
        }
    }

    /**
     * Another thread's computation of the key, or null. Throws "Recursive update" for one of this
     * thread's own that is not a guard.
     */
    private Computation computationOf(Object key, int hash) {
        Computation other = null;
        for (Computation c = computations; c != null; c = c.next) {
            if (c.hash == hash && (c.key == key || key.equals(c.key))) {
                if (c.owner != Thread.currentThread()) {
                    other = c;
                } else if (!c.guard) {
                    throw new IllegalStateException("Recursive update");
                }
            }
        }
        return other;
    }

    /**
     * Finds the node of a key the running thread is about to write. Its own computation of the key
     * throws "Recursive update". In a cooperative program another thread's computation of the key
     * is waited for, and the search repeats until the map did not change during the key's
     * callbacks, so nothing switches between the answer and the write.
     */
    private Node<K, V> findForWrite(Object key, int hash) {
        if (!Threads.cooperative()) {
            if (computations != null) {
                checkNotComputing(key, hash);
            }
            return find(key, hash);
        }
        while (true) {
            int seen = changes;
            Computation other = computationOf(key, hash);
            Node<K, V> p = find(key, hash);
            if (seen != changes) {
                continue;
            }
            if (other == null) {
                return p;
            }
            waitFor(other);
        }
    }

    /**
     * Parks, with the computation as blocker, until another thread's computation ends. An
     * interrupt is kept, as for a monitor.
     */
    private void waitFor(Computation c) {
        if (c.waiters == null) {
            c.waiters = new ArrayList<>();
        }
        c.waiters.add(Thread.currentThread());
        boolean interrupted = false;
        while (!c.done) {
            LockSupport.park(c);
            if (Thread.interrupted()) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private Computation begin(Object key, int hash, boolean guard) {
        Computation c = new Computation(hash, key, Thread.currentThread(), guard);
        c.next = computations;
        computations = c;
        changed();
        return c;
    }

    /** Ends a computation, which need not be the latest begun, and readies its waiters. */
    private void end(Computation c) {
        if (computations == c) {
            computations = c.next;
        } else {
            Computation p = computations;
            while (p.next != c) {
                p = p.next;
            }
            p.next = c.next;
        }
        c.done = true;
        changed();
        if (Threads.cooperative()) {
            if (c.waiters != null) {
                for (Thread t : c.waiters) {
                    LockSupport.unpark(t);
                }
            }
        }
    }

    /** Whether {@code p}'s value is {@code value}, asked with the key guarded from other threads. */
    private boolean holds(Object key, int hash, Node<K, V> p, Object value) {
        if (p.value == value) {
            return true;
        }
        if (Threads.cooperative()) {
            Computation guard = begin(key, hash, true);
            try {
                return value.equals(p.value);
            } finally {
                end(guard);
            }
        }
        return value.equals(p.value);
    }

    // Insertion, removal and growth.

    /** Links a node for a key that is absent, at the end of the order. */
    private void insert(int hash, K key, V value) {
        if (bins == null) {
            bins = newBins(firstLength);
        } else if (size >= threshold(bins.length) && bins.length < MAX_LENGTH) {
            bins = rehash(newBins(bins.length << 1));
        }
        Node<K, V> node = new Node<>(hash, key, value, insertions++);
        int index = hash & (bins.length - 1);
        node.next = bins[index];
        bins[index] = node;
        node.before = tail;
        if (tail == null) {
            head = node;
        } else {
            tail.after = node;
        }
        tail = node;
        size++;
        changed();
    }

    @SuppressWarnings("unchecked")
    private static <K, V> Node<K, V>[] newBins(int length) {
        return (Node<K, V>[]) new Node<?, ?>[length];
    }

    private Node<K, V>[] rehash(Node<K, V>[] grown) {
        int mask = grown.length - 1;
        for (Node<K, V> p = head; p != null; p = p.after) {
            int index = p.hash & mask;
            p.next = grown[index];
            grown[index] = p;
        }
        return grown;
    }

    /** Unlinks a node present in the map. */
    private void unlink(Node<K, V> node) {
        int index = node.hash & (bins.length - 1);
        Node<K, V> p = bins[index];
        if (p == node) {
            bins[index] = node.next;
        } else {
            while (p.next != node) {
                p = p.next;
            }
            p.next = node.next;
        }
        unlinkOrder(node);
        size--;
        changed();
    }

    private void unlinkOrder(Node<K, V> node) {
        if (node.before == null) {
            head = node.after;
        } else {
            node.before.after = node.after;
        }
        if (node.after == null) {
            tail = node.before;
        } else {
            node.after.before = node.before;
        }
        node.before = node;
    }

    // Map operations.

    @Override
    public int size() {
        return size;
    }

    @Override
    public boolean isEmpty() {
        return size == 0;
    }

    public long mappingCount() {
        return size;
    }

    @Override
    public V get(Object key) {
        Node<K, V> p = read(key);
        return p == null ? null : p.value;
    }

    @Override
    public boolean containsKey(Object key) {
        return read(key) != null;
    }

    @Override
    public boolean containsValue(Object value) {
        if (value == null) {
            throw new NullPointerException();
        }
        for (Node<K, V> p = head; p != null; p = p.after) {
            if (p.value == value || value.equals(p.value)) {
                return true;
            }
        }
        return false;
    }

    public boolean contains(Object value) {
        return containsValue(value);
    }

    /** Checks each map's entries against the other, asking the other map's values. */
    @Override
    public boolean equals(Object o) {
        if (o == this) {
            return true;
        }
        if (!(o instanceof Map<?, ?> m)) {
            return false;
        }
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            Node<K, V> p = it.next();
            Object other = m.get(p.key);
            if (other == null || (other != p.value && !other.equals(p.value))) {
                return false;
            }
        }
        for (Map.Entry<?, ?> e : m.entrySet()) {
            Object key = e.getKey();
            Object other = e.getValue();
            if (key == null || other == null) {
                return false;
            }
            V value = get(key);
            if (value == null || (other != value && !other.equals(value))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public V put(K key, V value) {
        return put(key, value, false);
    }

    @Override
    public V putIfAbsent(K key, V value) {
        return put(key, value, true);
    }

    private V put(K key, V value, boolean onlyIfAbsent) {
        if (key == null || value == null) {
            throw new NullPointerException();
        }
        int hash = spread(key.hashCode());
        Node<K, V> p = findForWrite(key, hash);
        if (p != null) {
            V old = p.value;
            if (!onlyIfAbsent) {
                p.value = value;
            }
            return old;
        }
        insert(hash, key, value);
        return null;
    }

    @Override
    public void putAll(Map<? extends K, ? extends V> m) {
        putEach(m);
    }

    private void putEach(Map<? extends K, ? extends V> m) {
        for (Map.Entry<? extends K, ? extends V> e : m.entrySet()) {
            put(e.getKey(), e.getValue(), false);
        }
    }

    @Override
    public V remove(Object key) {
        Node<K, V> p = findForWrite(key, spread(key.hashCode()));
        if (p == null) {
            return null;
        }
        unlink(p);
        return p.value;
    }

    @Override
    public boolean remove(Object key, Object value) {
        if (key == null) {
            throw new NullPointerException();
        }
        if (value == null) {
            return false;
        }
        int hash = spread(key.hashCode());
        Node<K, V> p = findForWrite(key, hash);
        if (p == null || !holds(key, hash, p, value)) {
            return false;
        }
        // The value's equals may have removed the node, which then points before at itself.
        if (p.before != p) {
            unlink(p);
        }
        return true;
    }

    @Override
    public boolean replace(K key, V oldValue, V newValue) {
        if (key == null || oldValue == null || newValue == null) {
            throw new NullPointerException();
        }
        int hash = spread(key.hashCode());
        Node<K, V> p = findForWrite(key, hash);
        if (p == null || !holds(key, hash, p, oldValue)) {
            return false;
        }
        p.value = newValue;
        return true;
    }

    @Override
    public V replace(K key, V value) {
        if (key == null || value == null) {
            throw new NullPointerException();
        }
        Node<K, V> p = findForWrite(key, spread(key.hashCode()));
        if (p == null) {
            return null;
        }
        V old = p.value;
        p.value = value;
        return old;
    }

    @Override
    public void clear() {
        if (!Threads.cooperative()) {
            for (Computation c = computations; c != null; c = c.next) {
                if (find(c.key, c.hash) != null) {
                    throw new IllegalStateException("Recursive update");
                }
            }
        }
        if (Threads.cooperative()) {
            while (true) {
                int seen = changes;
                Computation other = null;
                for (Computation c = computations; c != null; c = c.next) {
                    if (c.owner != Thread.currentThread()) {
                        other = c;
                    } else if (!c.guard && find(c.key, c.hash) != null) {
                        throw new IllegalStateException("Recursive update");
                    }
                }
                if (other == null) {
                    break;
                }
                if (seen == changes) {
                    waitFor(other);
                }
            }
        }
        for (Node<K, V> p = head; p != null; p = p.after) {
            p.before = p;
        }
        if (bins != null) {
            Arrays.fill(bins, null);
        }
        head = null;
        tail = null;
        size = 0;
        changed();
    }

    // Compute methods. The function runs with its key marked as computing, so it cannot write that
    // key; the result is then applied to the map as it is after the function returns.

    private interface Mapping<V> {
        V compute();
    }

    private V computing(Object key, int hash, Mapping<V> mapping) {
        Computation c = begin(key, hash, false);
        try {
            return mapping.compute();
        } finally {
            end(c);
        }
    }

    /** Stores a computed result into a node that stayed present while the function ran. */
    private void store(Node<K, V> p, V value) {
        if (value != null) {
            p.value = value;
        } else {
            unlink(p);
        }
    }

    @Override
    public V computeIfAbsent(K key, Function<? super K, ? extends V> mappingFunction) {
        if (key == null || mappingFunction == null) {
            throw new NullPointerException();
        }
        int hash = spread(key.hashCode());
        Node<K, V> p = findForWrite(key, hash);
        if (p != null) {
            return p.value;
        }
        V value = computing(key, hash, () -> mappingFunction.apply(key));
        if (value != null) {
            insert(hash, key, value);
        }
        return value;
    }

    @Override
    public V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        if (key == null || remappingFunction == null) {
            throw new NullPointerException();
        }
        int hash = spread(key.hashCode());
        Node<K, V> p = findForWrite(key, hash);
        if (p == null) {
            return null;
        }
        V old = p.value;
        V value = computing(key, hash, () -> remappingFunction.apply(key, old));
        store(p, value);
        return value;
    }

    @Override
    public V compute(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        if (key == null || remappingFunction == null) {
            throw new NullPointerException();
        }
        int hash = spread(key.hashCode());
        Node<K, V> p = findForWrite(key, hash);
        V old = p == null ? null : p.value;
        V value = computing(key, hash, () -> remappingFunction.apply(key, old));
        if (p != null) {
            store(p, value);
        } else if (value != null) {
            insert(hash, key, value);
        }
        return value;
    }

    @Override
    public V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
        if (key == null || value == null || remappingFunction == null) {
            throw new NullPointerException();
        }
        int hash = spread(key.hashCode());
        Node<K, V> p = findForWrite(key, hash);
        if (p == null) {
            insert(hash, key, value);
            return value;
        }
        V old = p.value;
        V merged = computing(key, hash, () -> remappingFunction.apply(old, value));
        store(p, merged);
        return merged;
    }

    // Views.

    @Override
    public KeySetView<K, V> keySet() {
        KeySetView<K, V> ks = keySet;
        if (ks == null) {
            ks = new KeySetView<>(this, null);
            keySet = ks;
        }
        return ks;
    }

    public KeySetView<K, V> keySet(V mappedValue) {
        if (mappedValue == null) {
            throw new NullPointerException();
        }
        return new KeySetView<>(this, mappedValue);
    }

    public static <K> KeySetView<K, Boolean> newKeySet() {
        return new KeySetView<>(new ConcurrentHashMap<>(), Boolean.TRUE);
    }

    public static <K> KeySetView<K, Boolean> newKeySet(int initialCapacity) {
        return new KeySetView<>(new ConcurrentHashMap<>(initialCapacity), Boolean.TRUE);
    }

    @Override
    public Collection<V> values() {
        Collection<V> vs = values;
        if (vs == null) {
            vs = new Values();
            values = vs;
        }
        return vs;
    }

    @Override
    public Set<Map.Entry<K, V>> entrySet() {
        Set<Map.Entry<K, V>> es = entrySet;
        if (es == null) {
            es = new Entries();
            entrySet = es;
        }
        return es;
    }

    public Enumeration<K> keys() {
        return new Traversal<>(n -> n.key);
    }

    public Enumeration<V> elements() {
        return new Traversal<>(n -> n.value);
    }

    /** A set of the keys, which can add keys when it has a value to map them to. */
    public static final class KeySetView<K, V> extends AbstractSet<K> implements Serializable {
        private final ConcurrentHashMap<K, V> map;
        private final V mappedValue;

        KeySetView(ConcurrentHashMap<K, V> map, V mappedValue) {
            this.map = map;
            this.mappedValue = mappedValue;
        }

        public ConcurrentHashMap<K, V> getMap() {
            return map;
        }

        public V getMappedValue() {
            return mappedValue;
        }

        @Override
        public int size() {
            return map.size();
        }

        @Override
        public boolean isEmpty() {
            return map.isEmpty();
        }

        @Override
        public boolean contains(Object o) {
            return map.containsKey(o);
        }

        @Override
        public boolean remove(Object o) {
            return map.remove(o) != null;
        }

        @Override
        public void clear() {
            map.clear();
        }

        @Override
        public Iterator<K> iterator() {
            return map.new Traversal<>(n -> n.key);
        }

        @Override
        public boolean add(K k) {
            if (mappedValue == null) {
                throw new UnsupportedOperationException();
            }
            return map.putIfAbsent(k, mappedValue) == null;
        }

        @Override
        public boolean addAll(Collection<? extends K> c) {
            if (mappedValue == null) {
                throw new UnsupportedOperationException();
            }
            boolean added = false;
            for (K k : c) {
                if (add(k)) {
                    added = true;
                }
            }
            return added;
        }

        @Override
        public int __jrtCharacteristics() {
            return VIEW_CHARACTERISTICS | Spliterator.DISTINCT;
        }
    }

    private final class Values extends AbstractCollection<V> {
        @Override
        public int size() {
            return size;
        }

        @Override
        public boolean contains(Object o) {
            return containsValue(o);
        }

        @Override
        public void clear() {
            ConcurrentHashMap.this.clear();
        }

        @Override
        public Iterator<V> iterator() {
            return new Traversal<>(n -> n.value);
        }

        @Override
        public int __jrtCharacteristics() {
            return VIEW_CHARACTERISTICS;
        }
    }

    private final class Entries extends AbstractSet<Map.Entry<K, V>> {
        @Override
        public int size() {
            return size;
        }

        @Override
        public boolean contains(Object o) {
            if (!(o instanceof Map.Entry<?, ?> e)) {
                return false;
            }
            Object key = e.getKey();
            if (key == null) {
                return false;
            }
            V v = get(key);
            Object expected = v == null ? null : e.getValue();
            return expected != null && (expected == v || expected.equals(v));
        }

        @Override
        public boolean remove(Object o) {
            return o instanceof Map.Entry<?, ?> e && e.getKey() != null
                    && ConcurrentHashMap.this.remove(e.getKey(), e.getValue());
        }

        @Override
        public boolean add(Map.Entry<K, V> e) {
            return put(e.getKey(), e.getValue()) == null;
        }

        @Override
        public void clear() {
            ConcurrentHashMap.this.clear();
        }

        @Override
        public Iterator<Map.Entry<K, V>> iterator() {
            return new Traversal<>(IteratorEntry::new);
        }

        @Override
        public int __jrtCharacteristics() {
            return VIEW_CHARACTERISTICS | Spliterator.DISTINCT;
        }
    }

    /** An entry from the entry set's iterator: the value as read by {@code next}, written through by {@code setValue}. */
    private final class IteratorEntry implements Map.Entry<K, V> {
        private final K key;
        private V value;

        IteratorEntry(Node<K, V> node) {
            key = node.key;
            value = node.value;
        }

        @Override
        public K getKey() {
            return key;
        }

        @Override
        public V getValue() {
            return value;
        }

        @Override
        public V setValue(V newValue) {
            if (newValue == null) {
                throw new NullPointerException();
            }
            V old = value;
            value = newValue;
            put(key, newValue);
            return old;
        }

        @Override
        public boolean equals(Object o) {
            return sameMapping(key, value, o);
        }

        @Override
        public int hashCode() {
            return key.hashCode() ^ value.hashCode();
        }

        @Override
        public String toString() {
            return key + "=" + value;
        }
    }

    /**
     * Walks the order list one node ahead, skipping removed nodes and stopping at the first node
     * inserted after construction. Serials compare by difference, which holds while fewer than
     * 2^31 insertions happen during one traversal.
     */
    private final class Traversal<E> implements Iterator<E>, Enumeration<E> {
        private final Function<Node<K, V>, E> project;
        private final int limit = insertions;
        private Node<K, V> upcoming;
        private Node<K, V> returned;

        Traversal(Function<Node<K, V>, E> project) {
            this.project = project;
            upcoming = head;
        }

        @Override
        public boolean hasNext() {
            return upcoming != null;
        }

        @Override
        public E next() {
            Node<K, V> node = upcoming;
            if (node == null) {
                throw new NoSuchElementException();
            }
            Node<K, V> p = node.after;
            while (p != null && p.before == p) {
                p = p.after;
            }
            upcoming = p != null && p.serial - limit < 0 ? p : null;
            returned = node;
            return project.apply(node);
        }

        @Override
        public void remove() {
            if (returned == null) {
                throw new IllegalStateException();
            }
            ConcurrentHashMap.this.remove(returned.key);
            returned = null;
        }

        @Override
        public boolean hasMoreElements() {
            return hasNext();
        }

        @Override
        public E nextElement() {
            return next();
        }
    }

    private Traversal<Node<K, V>> nodes() {
        return new Traversal<>(n -> n);
    }

    // Bulk operations: sequential, in iteration order, for every parallelism threshold.

    public void forEach(long parallelismThreshold, BiConsumer<? super K, ? super V> action) {
        Objects.requireNonNull(action);
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            Node<K, V> n = it.next();
            action.accept(n.key, n.value);
        }
    }

    public <U> void forEach(long parallelismThreshold, BiFunction<? super K, ? super V, ? extends U> transformer,
            Consumer<? super U> action) {
        Objects.requireNonNull(transformer);
        Objects.requireNonNull(action);
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            Node<K, V> n = it.next();
            U u = transformer.apply(n.key, n.value);
            if (u != null) {
                action.accept(u);
            }
        }
    }

    public <U> U search(long parallelismThreshold, BiFunction<? super K, ? super V, ? extends U> searchFunction) {
        Objects.requireNonNull(searchFunction);
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            Node<K, V> n = it.next();
            U u = searchFunction.apply(n.key, n.value);
            if (u != null) {
                return u;
            }
        }
        return null;
    }

    public <U> U reduce(long parallelismThreshold, BiFunction<? super K, ? super V, ? extends U> transformer,
            BiFunction<? super U, ? super U, ? extends U> reducer) {
        Objects.requireNonNull(transformer);
        Objects.requireNonNull(reducer);
        U result = null;
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            Node<K, V> n = it.next();
            U u = transformer.apply(n.key, n.value);
            if (u != null) {
                result = result == null ? u : reducer.apply(result, u);
            }
        }
        return result;
    }

    public double reduceToDouble(long parallelismThreshold, ToDoubleBiFunction<? super K, ? super V> transformer,
            double basis, DoubleBinaryOperator reducer) {
        Objects.requireNonNull(transformer);
        Objects.requireNonNull(reducer);
        double result = basis;
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            Node<K, V> n = it.next();
            result = reducer.applyAsDouble(result, transformer.applyAsDouble(n.key, n.value));
        }
        return result;
    }

    public long reduceToLong(long parallelismThreshold, ToLongBiFunction<? super K, ? super V> transformer,
            long basis, LongBinaryOperator reducer) {
        Objects.requireNonNull(transformer);
        Objects.requireNonNull(reducer);
        long result = basis;
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            Node<K, V> n = it.next();
            result = reducer.applyAsLong(result, transformer.applyAsLong(n.key, n.value));
        }
        return result;
    }

    public int reduceToInt(long parallelismThreshold, ToIntBiFunction<? super K, ? super V> transformer,
            int basis, IntBinaryOperator reducer) {
        Objects.requireNonNull(transformer);
        Objects.requireNonNull(reducer);
        int result = basis;
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            Node<K, V> n = it.next();
            result = reducer.applyAsInt(result, transformer.applyAsInt(n.key, n.value));
        }
        return result;
    }

    public void forEachKey(long parallelismThreshold, Consumer<? super K> action) {
        forEach(parallelismThreshold, (k, v) -> action.accept(k));
    }

    public <U> void forEachKey(long parallelismThreshold, Function<? super K, ? extends U> transformer,
            Consumer<? super U> action) {
        forEach(parallelismThreshold, (k, v) -> transformer.apply(k), action);
    }

    public <U> U searchKeys(long parallelismThreshold, Function<? super K, ? extends U> searchFunction) {
        return search(parallelismThreshold, (k, v) -> searchFunction.apply(k));
    }

    public K reduceKeys(long parallelismThreshold, BiFunction<? super K, ? super K, ? extends K> reducer) {
        return reduce(parallelismThreshold, (k, v) -> k, reducer);
    }

    public <U> U reduceKeys(long parallelismThreshold, Function<? super K, ? extends U> transformer,
            BiFunction<? super U, ? super U, ? extends U> reducer) {
        return reduce(parallelismThreshold, (k, v) -> transformer.apply(k), reducer);
    }

    public double reduceKeysToDouble(long parallelismThreshold, ToDoubleFunction<? super K> transformer,
            double basis, DoubleBinaryOperator reducer) {
        return reduceToDouble(parallelismThreshold, (k, v) -> transformer.applyAsDouble(k), basis, reducer);
    }

    public long reduceKeysToLong(long parallelismThreshold, ToLongFunction<? super K> transformer,
            long basis, LongBinaryOperator reducer) {
        return reduceToLong(parallelismThreshold, (k, v) -> transformer.applyAsLong(k), basis, reducer);
    }

    public int reduceKeysToInt(long parallelismThreshold, ToIntFunction<? super K> transformer,
            int basis, IntBinaryOperator reducer) {
        return reduceToInt(parallelismThreshold, (k, v) -> transformer.applyAsInt(k), basis, reducer);
    }

    public void forEachValue(long parallelismThreshold, Consumer<? super V> action) {
        forEach(parallelismThreshold, (k, v) -> action.accept(v));
    }

    public <U> void forEachValue(long parallelismThreshold, Function<? super V, ? extends U> transformer,
            Consumer<? super U> action) {
        forEach(parallelismThreshold, (k, v) -> transformer.apply(v), action);
    }

    public <U> U searchValues(long parallelismThreshold, Function<? super V, ? extends U> searchFunction) {
        return search(parallelismThreshold, (k, v) -> searchFunction.apply(v));
    }

    public V reduceValues(long parallelismThreshold, BiFunction<? super V, ? super V, ? extends V> reducer) {
        return reduce(parallelismThreshold, (k, v) -> v, reducer);
    }

    public <U> U reduceValues(long parallelismThreshold, Function<? super V, ? extends U> transformer,
            BiFunction<? super U, ? super U, ? extends U> reducer) {
        return reduce(parallelismThreshold, (k, v) -> transformer.apply(v), reducer);
    }

    public double reduceValuesToDouble(long parallelismThreshold, ToDoubleFunction<? super V> transformer,
            double basis, DoubleBinaryOperator reducer) {
        return reduceToDouble(parallelismThreshold, (k, v) -> transformer.applyAsDouble(v), basis, reducer);
    }

    public long reduceValuesToLong(long parallelismThreshold, ToLongFunction<? super V> transformer,
            long basis, LongBinaryOperator reducer) {
        return reduceToLong(parallelismThreshold, (k, v) -> transformer.applyAsLong(v), basis, reducer);
    }

    public int reduceValuesToInt(long parallelismThreshold, ToIntFunction<? super V> transformer,
            int basis, IntBinaryOperator reducer) {
        return reduceToInt(parallelismThreshold, (k, v) -> transformer.applyAsInt(v), basis, reducer);
    }

    public void forEachEntry(long parallelismThreshold, Consumer<? super Map.Entry<K, V>> action) {
        Objects.requireNonNull(action);
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            action.accept(it.next());
        }
    }

    public <U> void forEachEntry(long parallelismThreshold, Function<Map.Entry<K, V>, ? extends U> transformer,
            Consumer<? super U> action) {
        Objects.requireNonNull(transformer);
        Objects.requireNonNull(action);
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            U u = transformer.apply(it.next());
            if (u != null) {
                action.accept(u);
            }
        }
    }

    public <U> U searchEntries(long parallelismThreshold, Function<Map.Entry<K, V>, ? extends U> searchFunction) {
        Objects.requireNonNull(searchFunction);
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            U u = searchFunction.apply(it.next());
            if (u != null) {
                return u;
            }
        }
        return null;
    }

    public Map.Entry<K, V> reduceEntries(long parallelismThreshold,
            BiFunction<Map.Entry<K, V>, Map.Entry<K, V>, ? extends Map.Entry<K, V>> reducer) {
        Objects.requireNonNull(reducer);
        Map.Entry<K, V> result = null;
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            Map.Entry<K, V> e = it.next();
            result = result == null ? e : reducer.apply(result, e);
        }
        return result;
    }

    public <U> U reduceEntries(long parallelismThreshold, Function<Map.Entry<K, V>, ? extends U> transformer,
            BiFunction<? super U, ? super U, ? extends U> reducer) {
        Objects.requireNonNull(transformer);
        Objects.requireNonNull(reducer);
        U result = null;
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            U u = transformer.apply(it.next());
            if (u != null) {
                result = result == null ? u : reducer.apply(result, u);
            }
        }
        return result;
    }

    public double reduceEntriesToDouble(long parallelismThreshold, ToDoubleFunction<Map.Entry<K, V>> transformer,
            double basis, DoubleBinaryOperator reducer) {
        Objects.requireNonNull(transformer);
        Objects.requireNonNull(reducer);
        double result = basis;
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            result = reducer.applyAsDouble(result, transformer.applyAsDouble(it.next()));
        }
        return result;
    }

    public long reduceEntriesToLong(long parallelismThreshold, ToLongFunction<Map.Entry<K, V>> transformer,
            long basis, LongBinaryOperator reducer) {
        Objects.requireNonNull(transformer);
        Objects.requireNonNull(reducer);
        long result = basis;
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            result = reducer.applyAsLong(result, transformer.applyAsLong(it.next()));
        }
        return result;
    }

    public int reduceEntriesToInt(long parallelismThreshold, ToIntFunction<Map.Entry<K, V>> transformer,
            int basis, IntBinaryOperator reducer) {
        Objects.requireNonNull(transformer);
        Objects.requireNonNull(reducer);
        int result = basis;
        for (Traversal<Node<K, V>> it = nodes(); it.hasNext(); ) {
            result = reducer.applyAsInt(result, transformer.applyAsInt(it.next()));
        }
        return result;
    }
}
