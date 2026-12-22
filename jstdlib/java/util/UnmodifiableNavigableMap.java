package java.util;

/**
 * The wrapper of {@code Collections.unmodifiableNavigableMap}. Its navigation methods hand out
 * read-only copies. Fixture CollectionsSortedWrappers holds the JVM's answers.
 */
class UnmodifiableNavigableMap<K, V> extends UnmodifiableSortedMap<K, V> implements NavigableMap<K, V> {
    private final NavigableMap<K, V> map;

    @SuppressWarnings("unchecked")
    UnmodifiableNavigableMap(NavigableMap<K, ? extends V> map) {
        super(map);
        this.map = (NavigableMap<K, V>) map;
    }

    private static <K, V> Entry<K, V> readOnly(Entry<K, V> entry) {
        return entry == null ? null : UnmodifiableEntrySet.wrap(entry);
    }

    @Override
    public Entry<K, V> pollFirstEntry() {
        throw new UnsupportedOperationException();
    }

    @Override
    public Entry<K, V> pollLastEntry() {
        throw new UnsupportedOperationException();
    }

    @Override
    public Entry<K, V> lowerEntry(K key) {
        return readOnly(map.lowerEntry(key));
    }

    @Override
    public K lowerKey(K key) {
        return map.lowerKey(key);
    }

    @Override
    public Entry<K, V> floorEntry(K key) {
        return readOnly(map.floorEntry(key));
    }

    @Override
    public K floorKey(K key) {
        return map.floorKey(key);
    }

    @Override
    public Entry<K, V> ceilingEntry(K key) {
        return readOnly(map.ceilingEntry(key));
    }

    @Override
    public K ceilingKey(K key) {
        return map.ceilingKey(key);
    }

    @Override
    public Entry<K, V> higherEntry(K key) {
        return readOnly(map.higherEntry(key));
    }

    @Override
    public K higherKey(K key) {
        return map.higherKey(key);
    }

    @Override
    public NavigableMap<K, V> descendingMap() {
        return new UnmodifiableNavigableMap<>(map.descendingMap());
    }

    @Override
    public NavigableMap<K, V> reversed() {
        return descendingMap();
    }

    @Override
    public NavigableSet<K> navigableKeySet() {
        return new UnmodifiableNavigableSet<>(map.navigableKeySet());
    }

    @Override
    public NavigableSet<K> descendingKeySet() {
        return new UnmodifiableNavigableSet<>(map.descendingKeySet());
    }

    @Override
    public NavigableMap<K, V> subMap(K fromKey, boolean fromInclusive, K toKey, boolean toInclusive) {
        return new UnmodifiableNavigableMap<>(map.subMap(fromKey, fromInclusive, toKey, toInclusive));
    }

    @Override
    public NavigableMap<K, V> headMap(K toKey, boolean inclusive) {
        return new UnmodifiableNavigableMap<>(map.headMap(toKey, inclusive));
    }

    @Override
    public NavigableMap<K, V> tailMap(K fromKey, boolean inclusive) {
        return new UnmodifiableNavigableMap<>(map.tailMap(fromKey, inclusive));
    }
}
