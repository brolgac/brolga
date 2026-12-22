package java.util;

/**
 * The empty sorted set and map that {@code Collections.emptyNavigableSet} and
 * {@code Collections.emptyNavigableMap} (and the sorted forms) return. They are unmodifiable views
 * of an empty tree collection, made on first use and shared by every call after it. Fixture
 * CollectionsEmptySorted holds the JVM's answers.
 */
final class EmptySortedCollections {
    static final NavigableSet<Object> SET = new UnmodifiableNavigableSet<>(new TreeSet<>());
    static final NavigableMap<Object, Object> MAP = new EmptyMap();

    private EmptySortedCollections() {
    }

    /** The map's key set is the shared empty set, as the key set of a fixed map is one object. */
    private static final class EmptyMap extends UnmodifiableNavigableMap<Object, Object> {
        EmptyMap() {
            super(new TreeMap<>());
        }

        @Override
        public NavigableSet<Object> navigableKeySet() {
            return SET;
        }
    }
}
