package java.util;

import java.io.Serializable;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * The wrappers of {@code Collections.synchronizedCollection}, {@code Set}, {@code SortedSet},
 * {@code NavigableSet}, {@code List}, {@code Map}, {@code SortedMap} and {@code NavigableMap}.
 * Every method locks the mutex and passes to the backing object, defaults included, so an override
 * there still runs. Iterators are the backing ones: the caller locks the wrapper while traversing.
 */
final class SynchronizedCollections {
    private SynchronizedCollections() {}

    static class OfCollection<E> implements Collection<E>, Serializable {
        private final Collection<E> base;
        final Object mutex;

        OfCollection(Collection<E> base) {
            this.base = Objects.requireNonNull(base);
            this.mutex = this;
        }

        OfCollection(Collection<E> base, Object mutex) {
            this.base = base;
            this.mutex = mutex;
        }

        @Override
        public int size() {
            synchronized (mutex) {
                return base.size();
            }
        }

        @Override
        public boolean isEmpty() {
            synchronized (mutex) {
                return base.isEmpty();
            }
        }

        @Override
        public boolean contains(Object o) {
            synchronized (mutex) {
                return base.contains(o);
            }
        }

        @Override
        public Iterator<E> iterator() {
            return base.iterator();
        }

        @Override
        public Object[] toArray() {
            synchronized (mutex) {
                return base.toArray();
            }
        }

        @Override
        public <T> T[] toArray(T[] a) {
            synchronized (mutex) {
                return base.toArray(a);
            }
        }

        @Override
        public <T> T[] toArray(IntFunction<T[]> generator) {
            synchronized (mutex) {
                return base.toArray(generator);
            }
        }

        @Override
        public boolean add(E e) {
            synchronized (mutex) {
                return base.add(e);
            }
        }

        @Override
        public boolean remove(Object o) {
            synchronized (mutex) {
                return base.remove(o);
            }
        }

        @Override
        public boolean containsAll(Collection<?> c) {
            synchronized (mutex) {
                return base.containsAll(c);
            }
        }

        @Override
        public boolean addAll(Collection<? extends E> c) {
            synchronized (mutex) {
                return base.addAll(c);
            }
        }

        @Override
        public boolean removeAll(Collection<?> c) {
            synchronized (mutex) {
                return base.removeAll(c);
            }
        }

        @Override
        public boolean retainAll(Collection<?> c) {
            synchronized (mutex) {
                return base.retainAll(c);
            }
        }

        @Override
        public boolean removeIf(Predicate<? super E> filter) {
            synchronized (mutex) {
                return base.removeIf(filter);
            }
        }

        @Override
        public void clear() {
            synchronized (mutex) {
                base.clear();
            }
        }

        @Override
        public void forEach(Consumer<? super E> action) {
            synchronized (mutex) {
                base.forEach(action);
            }
        }

        @Override
        public Spliterator<E> spliterator() {
            return base.spliterator();
        }

        @Override
        public Stream<E> stream() {
            return base.stream();
        }

        @Override
        public Stream<E> parallelStream() {
            return base.parallelStream();
        }

        @Override
        public int __jrtCharacteristics() {
            return base.__jrtCharacteristics();
        }

        @Override
        @SuppressWarnings("unchecked")
        public Comparator<? super E> __jrtComparator() {
            return (Comparator<? super E>) base.__jrtComparator();
        }

        @Override
        public String toString() {
            synchronized (mutex) {
                return base.toString();
            }
        }
    }

    static class OfSet<E> extends OfCollection<E> implements Set<E> {
        private final Set<E> set;

        OfSet(Set<E> set) {
            super(set);
            this.set = set;
        }

        OfSet(Set<E> set, Object mutex) {
            super(set, mutex);
            this.set = set;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            synchronized (mutex) {
                return set.equals(o);
            }
        }

        @Override
        public int hashCode() {
            synchronized (mutex) {
                return set.hashCode();
            }
        }
    }

    static class OfSortedSet<E> extends OfSet<E> implements SortedSet<E> {
        private final SortedSet<E> sorted;

        OfSortedSet(SortedSet<E> sorted) {
            super(sorted);
            this.sorted = sorted;
        }

        OfSortedSet(SortedSet<E> sorted, Object mutex) {
            super(sorted, mutex);
            this.sorted = sorted;
        }

        @Override
        public Comparator<? super E> comparator() {
            synchronized (mutex) {
                return sorted.comparator();
            }
        }

        @Override
        public SortedSet<E> subSet(E fromElement, E toElement) {
            synchronized (mutex) {
                return new OfSortedSet<>(sorted.subSet(fromElement, toElement), mutex);
            }
        }

        @Override
        public SortedSet<E> headSet(E toElement) {
            synchronized (mutex) {
                return new OfSortedSet<>(sorted.headSet(toElement), mutex);
            }
        }

        @Override
        public SortedSet<E> tailSet(E fromElement) {
            synchronized (mutex) {
                return new OfSortedSet<>(sorted.tailSet(fromElement), mutex);
            }
        }

        @Override
        public SortedSet<E> reversed() {
            synchronized (mutex) {
                return new OfSortedSet<>(sorted.reversed(), mutex);
            }
        }

        @Override
        public E first() {
            synchronized (mutex) {
                return sorted.first();
            }
        }

        @Override
        public E last() {
            synchronized (mutex) {
                return sorted.last();
            }
        }

        @Override
        public E getFirst() {
            synchronized (mutex) {
                return sorted.getFirst();
            }
        }

        @Override
        public E getLast() {
            synchronized (mutex) {
                return sorted.getLast();
            }
        }

        @Override
        public E removeFirst() {
            synchronized (mutex) {
                return sorted.removeFirst();
            }
        }

        @Override
        public E removeLast() {
            synchronized (mutex) {
                return sorted.removeLast();
            }
        }
    }

    static class OfList<E> extends OfCollection<E> implements List<E> {
        private final List<E> list;

        OfList(List<E> list) {
            super(list);
            this.list = list;
        }

        OfList(List<E> list, Object mutex) {
            super(list, mutex);
            this.list = list;
        }

        static <E> OfList<E> of(List<E> list) {
            return list instanceof RandomAccess ? new OfRandomAccessList<>(Objects.requireNonNull(list))
                    : new OfList<>(list);
        }

        /** A view of a list that locks {@code mutex}, as a synchronized list's sublist does. */
        static <E> OfList<E> of(List<E> list, Object mutex) {
            return list instanceof RandomAccess ? new OfRandomAccessList<>(list, mutex) : new OfList<>(list, mutex);
        }

        @Override
        public List<E> reversed() {
            synchronized (mutex) {
                return of(list.reversed(), mutex);
            }
        }

        @Override
        public E get(int index) {
            synchronized (mutex) {
                return list.get(index);
            }
        }

        @Override
        public E set(int index, E element) {
            synchronized (mutex) {
                return list.set(index, element);
            }
        }

        @Override
        public void add(int index, E element) {
            synchronized (mutex) {
                list.add(index, element);
            }
        }

        @Override
        public E remove(int index) {
            synchronized (mutex) {
                return list.remove(index);
            }
        }

        @Override
        public boolean addAll(int index, Collection<? extends E> c) {
            synchronized (mutex) {
                return list.addAll(index, c);
            }
        }

        @Override
        public int indexOf(Object o) {
            synchronized (mutex) {
                return list.indexOf(o);
            }
        }

        @Override
        public int lastIndexOf(Object o) {
            synchronized (mutex) {
                return list.lastIndexOf(o);
            }
        }

        @Override
        public ListIterator<E> listIterator() {
            return list.listIterator();
        }

        @Override
        public ListIterator<E> listIterator(int index) {
            return list.listIterator(index);
        }

        @Override
        public List<E> subList(int fromIndex, int toIndex) {
            synchronized (mutex) {
                return of(list.subList(fromIndex, toIndex), mutex);
            }
        }

        @Override
        public void replaceAll(UnaryOperator<E> operator) {
            synchronized (mutex) {
                list.replaceAll(operator);
            }
        }

        @Override
        public void sort(Comparator<? super E> c) {
            synchronized (mutex) {
                list.sort(c);
            }
        }

        @Override
        public void addFirst(E e) {
            synchronized (mutex) {
                list.addFirst(e);
            }
        }

        @Override
        public void addLast(E e) {
            synchronized (mutex) {
                list.addLast(e);
            }
        }

        @Override
        public E getFirst() {
            synchronized (mutex) {
                return list.getFirst();
            }
        }

        @Override
        public E getLast() {
            synchronized (mutex) {
                return list.getLast();
            }
        }

        @Override
        public E removeFirst() {
            synchronized (mutex) {
                return list.removeFirst();
            }
        }

        @Override
        public E removeLast() {
            synchronized (mutex) {
                return list.removeLast();
            }
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            synchronized (mutex) {
                return list.equals(o);
            }
        }

        @Override
        public int hashCode() {
            synchronized (mutex) {
                return list.hashCode();
            }
        }
    }

    static final class OfRandomAccessList<E> extends OfList<E> implements RandomAccess {
        OfRandomAccessList(List<E> list) {
            super(list);
        }

        OfRandomAccessList(List<E> list, Object mutex) {
            super(list, mutex);
        }
    }

    static class OfMap<K, V> implements Map<K, V>, Serializable {
        private final Map<K, V> map;
        final Object mutex;
        private Set<K> keys;
        private Set<Map.Entry<K, V>> entries;
        private Collection<V> values;

        OfMap(Map<K, V> map) {
            this.map = Objects.requireNonNull(map);
            this.mutex = this;
        }

        OfMap(Map<K, V> map, Object mutex) {
            this.map = map;
            this.mutex = mutex;
        }

        @Override
        public int size() {
            synchronized (mutex) {
                return map.size();
            }
        }

        @Override
        public boolean isEmpty() {
            synchronized (mutex) {
                return map.isEmpty();
            }
        }

        @Override
        public boolean containsKey(Object key) {
            synchronized (mutex) {
                return map.containsKey(key);
            }
        }

        @Override
        public boolean containsValue(Object value) {
            synchronized (mutex) {
                return map.containsValue(value);
            }
        }

        @Override
        public V get(Object key) {
            synchronized (mutex) {
                return map.get(key);
            }
        }

        @Override
        public V put(K key, V value) {
            synchronized (mutex) {
                return map.put(key, value);
            }
        }

        @Override
        public V remove(Object key) {
            synchronized (mutex) {
                return map.remove(key);
            }
        }

        @Override
        public void putAll(Map<? extends K, ? extends V> m) {
            synchronized (mutex) {
                map.putAll(m);
            }
        }

        @Override
        public void clear() {
            synchronized (mutex) {
                map.clear();
            }
        }

        @Override
        public Set<K> keySet() {
            synchronized (mutex) {
                if (keys == null) {
                    keys = new OfSet<>(map.keySet(), mutex);
                }
                return keys;
            }
        }

        @Override
        public Set<Map.Entry<K, V>> entrySet() {
            synchronized (mutex) {
                if (entries == null) {
                    entries = new OfSet<>(map.entrySet(), mutex);
                }
                return entries;
            }
        }

        @Override
        public Collection<V> values() {
            synchronized (mutex) {
                if (values == null) {
                    values = new OfCollection<>(map.values(), mutex);
                }
                return values;
            }
        }

        @Override
        public V getOrDefault(Object key, V defaultValue) {
            synchronized (mutex) {
                return map.getOrDefault(key, defaultValue);
            }
        }

        @Override
        public void forEach(BiConsumer<? super K, ? super V> action) {
            synchronized (mutex) {
                map.forEach(action);
            }
        }

        @Override
        public void replaceAll(BiFunction<? super K, ? super V, ? extends V> function) {
            synchronized (mutex) {
                map.replaceAll(function);
            }
        }

        @Override
        public V putIfAbsent(K key, V value) {
            synchronized (mutex) {
                return map.putIfAbsent(key, value);
            }
        }

        @Override
        public boolean remove(Object key, Object value) {
            synchronized (mutex) {
                return map.remove(key, value);
            }
        }

        @Override
        public boolean replace(K key, V oldValue, V newValue) {
            synchronized (mutex) {
                return map.replace(key, oldValue, newValue);
            }
        }

        @Override
        public V replace(K key, V value) {
            synchronized (mutex) {
                return map.replace(key, value);
            }
        }

        @Override
        public V computeIfAbsent(K key, Function<? super K, ? extends V> function) {
            synchronized (mutex) {
                return map.computeIfAbsent(key, function);
            }
        }

        @Override
        public V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> function) {
            synchronized (mutex) {
                return map.computeIfPresent(key, function);
            }
        }

        @Override
        public V compute(K key, BiFunction<? super K, ? super V, ? extends V> function) {
            synchronized (mutex) {
                return map.compute(key, function);
            }
        }

        @Override
        public V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> function) {
            synchronized (mutex) {
                return map.merge(key, value, function);
            }
        }

        @Override
        public boolean equals(Object o) {
            synchronized (mutex) {
                return this == o || map.equals(o);
            }
        }

        @Override
        public int hashCode() {
            synchronized (mutex) {
                return map.hashCode();
            }
        }

        @Override
        public String toString() {
            synchronized (mutex) {
                return map.toString();
            }
        }
    }

    /**
     * The sequenced part of a synchronized sorted map. Its reversed() is SortedMap's view, which
     * reaches the map through the wrapper, so each call it makes takes the lock.
     */
    abstract static class OfSequencedMap<K, V> extends OfMap<K, V> implements SequencedMap<K, V> {
        private final SequencedMap<K, V> sequenced;

        OfSequencedMap(SequencedMap<K, V> sequenced) {
            super(sequenced);
            this.sequenced = sequenced;
        }

        OfSequencedMap(SequencedMap<K, V> sequenced, Object mutex) {
            super(sequenced, mutex);
            this.sequenced = sequenced;
        }

        @Override
        public Map.Entry<K, V> firstEntry() {
            synchronized (mutex) {
                return sequenced.firstEntry();
            }
        }

        @Override
        public Map.Entry<K, V> lastEntry() {
            synchronized (mutex) {
                return sequenced.lastEntry();
            }
        }

        @Override
        public Map.Entry<K, V> pollFirstEntry() {
            synchronized (mutex) {
                return sequenced.pollFirstEntry();
            }
        }

        @Override
        public Map.Entry<K, V> pollLastEntry() {
            synchronized (mutex) {
                return sequenced.pollLastEntry();
            }
        }
    }

    static class OfSortedMap<K, V> extends OfSequencedMap<K, V> implements SortedMap<K, V> {
        private final SortedMap<K, V> sorted;

        OfSortedMap(SortedMap<K, V> sorted) {
            super(sorted);
            this.sorted = sorted;
        }

        OfSortedMap(SortedMap<K, V> sorted, Object mutex) {
            super(sorted, mutex);
            this.sorted = sorted;
        }

        @Override
        public Comparator<? super K> comparator() {
            synchronized (mutex) {
                return sorted.comparator();
            }
        }

        @Override
        public SortedMap<K, V> subMap(K fromKey, K toKey) {
            synchronized (mutex) {
                return new OfSortedMap<>(sorted.subMap(fromKey, toKey), mutex);
            }
        }

        @Override
        public SortedMap<K, V> headMap(K toKey) {
            synchronized (mutex) {
                return new OfSortedMap<>(sorted.headMap(toKey), mutex);
            }
        }

        @Override
        public SortedMap<K, V> tailMap(K fromKey) {
            synchronized (mutex) {
                return new OfSortedMap<>(sorted.tailMap(fromKey), mutex);
            }
        }

        @Override
        public K firstKey() {
            synchronized (mutex) {
                return sorted.firstKey();
            }
        }

        @Override
        public K lastKey() {
            synchronized (mutex) {
                return sorted.lastKey();
            }
        }
    }

    static final class OfNavigableMap<K, V> extends OfSortedMap<K, V> implements NavigableMap<K, V> {
        private final NavigableMap<K, V> navigable;

        OfNavigableMap(NavigableMap<K, V> navigable) {
            super(navigable);
            this.navigable = navigable;
        }

        OfNavigableMap(NavigableMap<K, V> navigable, Object mutex) {
            super(navigable, mutex);
            this.navigable = navigable;
        }

        @Override
        public Map.Entry<K, V> lowerEntry(K key) {
            synchronized (mutex) {
                return navigable.lowerEntry(key);
            }
        }

        @Override
        public K lowerKey(K key) {
            synchronized (mutex) {
                return navigable.lowerKey(key);
            }
        }

        @Override
        public Map.Entry<K, V> floorEntry(K key) {
            synchronized (mutex) {
                return navigable.floorEntry(key);
            }
        }

        @Override
        public K floorKey(K key) {
            synchronized (mutex) {
                return navigable.floorKey(key);
            }
        }

        @Override
        public Map.Entry<K, V> ceilingEntry(K key) {
            synchronized (mutex) {
                return navigable.ceilingEntry(key);
            }
        }

        @Override
        public K ceilingKey(K key) {
            synchronized (mutex) {
                return navigable.ceilingKey(key);
            }
        }

        @Override
        public Map.Entry<K, V> higherEntry(K key) {
            synchronized (mutex) {
                return navigable.higherEntry(key);
            }
        }

        @Override
        public K higherKey(K key) {
            synchronized (mutex) {
                return navigable.higherKey(key);
            }
        }

        @Override
        public NavigableMap<K, V> descendingMap() {
            synchronized (mutex) {
                return new OfNavigableMap<>(navigable.descendingMap(), mutex);
            }
        }

        @Override
        public NavigableMap<K, V> reversed() {
            synchronized (mutex) {
                return new OfNavigableMap<>(navigable.descendingMap(), mutex);
            }
        }

        @Override
        public NavigableSet<K> navigableKeySet() {
            synchronized (mutex) {
                return new OfNavigableSet<>(navigable.navigableKeySet(), mutex);
            }
        }

        @Override
        public NavigableSet<K> keySet() {
            synchronized (mutex) {
                return new OfNavigableSet<>(navigable.navigableKeySet(), mutex);
            }
        }

        @Override
        public NavigableSet<K> descendingKeySet() {
            synchronized (mutex) {
                return new OfNavigableSet<>(navigable.descendingKeySet(), mutex);
            }
        }

        @Override
        public NavigableMap<K, V> subMap(K fromKey, boolean fromInclusive, K toKey, boolean toInclusive) {
            synchronized (mutex) {
                return new OfNavigableMap<>(navigable.subMap(fromKey, fromInclusive, toKey, toInclusive), mutex);
            }
        }

        @Override
        public NavigableMap<K, V> headMap(K toKey, boolean inclusive) {
            synchronized (mutex) {
                return new OfNavigableMap<>(navigable.headMap(toKey, inclusive), mutex);
            }
        }

        @Override
        public NavigableMap<K, V> tailMap(K fromKey, boolean inclusive) {
            synchronized (mutex) {
                return new OfNavigableMap<>(navigable.tailMap(fromKey, inclusive), mutex);
            }
        }

        @Override
        public NavigableMap<K, V> subMap(K fromKey, K toKey) {
            synchronized (mutex) {
                return new OfNavigableMap<>(navigable.subMap(fromKey, true, toKey, false), mutex);
            }
        }

        @Override
        public NavigableMap<K, V> headMap(K toKey) {
            synchronized (mutex) {
                return new OfNavigableMap<>(navigable.headMap(toKey, false), mutex);
            }
        }

        @Override
        public NavigableMap<K, V> tailMap(K fromKey) {
            synchronized (mutex) {
                return new OfNavigableMap<>(navigable.tailMap(fromKey, true), mutex);
            }
        }
    }

    static final class OfNavigableSet<E> extends OfSortedSet<E> implements NavigableSet<E> {
        private final NavigableSet<E> navigable;

        OfNavigableSet(NavigableSet<E> navigable) {
            super(navigable);
            this.navigable = navigable;
        }

        OfNavigableSet(NavigableSet<E> navigable, Object mutex) {
            super(navigable, mutex);
            this.navigable = navigable;
        }

        @Override
        public E lower(E e) {
            synchronized (mutex) {
                return navigable.lower(e);
            }
        }

        @Override
        public E floor(E e) {
            synchronized (mutex) {
                return navigable.floor(e);
            }
        }

        @Override
        public E ceiling(E e) {
            synchronized (mutex) {
                return navigable.ceiling(e);
            }
        }

        @Override
        public E higher(E e) {
            synchronized (mutex) {
                return navigable.higher(e);
            }
        }

        @Override
        public E pollFirst() {
            synchronized (mutex) {
                return navigable.pollFirst();
            }
        }

        @Override
        public E pollLast() {
            synchronized (mutex) {
                return navigable.pollLast();
            }
        }

        @Override
        public NavigableSet<E> descendingSet() {
            synchronized (mutex) {
                return new OfNavigableSet<>(navigable.descendingSet(), mutex);
            }
        }

        @Override
        public NavigableSet<E> reversed() {
            synchronized (mutex) {
                return new OfNavigableSet<>(navigable.descendingSet(), mutex);
            }
        }

        @Override
        public Iterator<E> descendingIterator() {
            synchronized (mutex) {
                return navigable.descendingIterator();
            }
        }

        @Override
        public NavigableSet<E> subSet(E fromElement, boolean fromInclusive, E toElement, boolean toInclusive) {
            synchronized (mutex) {
                NavigableSet<E> sub = navigable.subSet(fromElement, fromInclusive, toElement, toInclusive);
                return new OfNavigableSet<>(sub, mutex);
            }
        }

        @Override
        public NavigableSet<E> headSet(E toElement, boolean inclusive) {
            synchronized (mutex) {
                return new OfNavigableSet<>(navigable.headSet(toElement, inclusive), mutex);
            }
        }

        @Override
        public NavigableSet<E> tailSet(E fromElement, boolean inclusive) {
            synchronized (mutex) {
                return new OfNavigableSet<>(navigable.tailSet(fromElement, inclusive), mutex);
            }
        }

        @Override
        public NavigableSet<E> subSet(E fromElement, E toElement) {
            synchronized (mutex) {
                return new OfNavigableSet<>(navigable.subSet(fromElement, true, toElement, false), mutex);
            }
        }

        @Override
        public NavigableSet<E> headSet(E toElement) {
            synchronized (mutex) {
                return new OfNavigableSet<>(navigable.headSet(toElement, false), mutex);
            }
        }

        @Override
        public NavigableSet<E> tailSet(E fromElement) {
            synchronized (mutex) {
                return new OfNavigableSet<>(navigable.tailSet(fromElement, true), mutex);
            }
        }
    }
}
