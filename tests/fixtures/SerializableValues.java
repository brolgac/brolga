import java.io.Serializable;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.stream.*;

/**
 * Which values of the library's factories are Serializable. The documentation says so for each of
 * those in promised(), whose arguments here are serializable where it asks for that. For those in
 * others() it says nothing, or that they aren't.
 */
public class SerializableValues {
    static void is(String what, Object value) {
        System.out.println(what + " " + (value instanceof Serializable));
    }

    static void comparators() {
        Comparator<String> given = String.CASE_INSENSITIVE_ORDER;
        Function<String, Integer> length = (Function<String, Integer> & Serializable) String::length;
        ToIntFunction<String> toInt = (ToIntFunction<String> & Serializable) String::length;
        ToLongFunction<String> toLong = (ToLongFunction<String> & Serializable) String::length;
        ToDoubleFunction<String> toDouble = (ToDoubleFunction<String> & Serializable) String::length;
        is("String.CASE_INSENSITIVE_ORDER", given);
        is("Collections.reverseOrder()", Collections.reverseOrder());
        is("Collections.reverseOrder(null)", Collections.reverseOrder(null));
        is("Collections.reverseOrder(comparator)", Collections.reverseOrder(given));
        is("Comparator.reversed", given.reversed());
        is("Comparator.reversed twice", given.reversed().reversed());
        is("Comparator.naturalOrder", Comparator.<String>naturalOrder());
        is("Comparator.naturalOrder reversed", Comparator.<String>naturalOrder().reversed());
        is("Comparator.reverseOrder", Comparator.<String>reverseOrder());
        is("Comparator.reverseOrder reversed", Comparator.<String>reverseOrder().reversed());
        is("Comparator.nullsFirst", Comparator.nullsFirst(given));
        is("Comparator.nullsFirst(null)", Comparator.nullsFirst(null));
        is("Comparator.nullsFirst thenComparing", Comparator.nullsFirst(given).thenComparing(given));
        is("Comparator.nullsFirst reversed", Comparator.nullsFirst(given).reversed());
        is("Comparator.nullsLast", Comparator.nullsLast(given));
        is("Comparator.nullsLast(null)", Comparator.nullsLast(null));
        is("Comparator.comparing", Comparator.comparing(length));
        is("Comparator.comparing with a comparator", Comparator.comparing(length, Comparator.reverseOrder()));
        is("Comparator.comparingInt", Comparator.comparingInt(toInt));
        is("Comparator.comparingLong", Comparator.comparingLong(toLong));
        is("Comparator.comparingDouble", Comparator.comparingDouble(toDouble));
        is("thenComparing(comparator)", given.thenComparing(given));
        is("thenComparing(function)", given.thenComparing(length));
        is("thenComparing(function, comparator)", given.thenComparing(length, Comparator.reverseOrder()));
        is("thenComparingInt", given.thenComparingInt(toInt));
        is("thenComparingLong", given.thenComparingLong(toLong));
        is("thenComparingDouble", given.thenComparingDouble(toDouble));
        is("Map.Entry.comparingByKey", Map.Entry.<String, String>comparingByKey());
        is("Map.Entry.comparingByValue", Map.Entry.<String, String>comparingByValue());
        is("Map.Entry.comparingByKey(comparator)", Map.Entry.<String, String>comparingByKey(given));
        is("Map.Entry.comparingByValue(comparator)", Map.Entry.<String, String>comparingByValue(given));
    }

    static void unmodifiable() {
        Integer[] twelve = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12};
        is("List.of()", List.of());
        is("List.of(1)", List.of(1));
        is("List.of(2)", List.of(1, 2));
        is("List.of(3)", List.of(1, 2, 3));
        is("List.of(array)", List.of(twelve));
        is("List.copyOf", List.copyOf(new ArrayList<>(List.of(1, 2))));
        is("Set.of()", Set.of());
        is("Set.of(1)", Set.of(1));
        is("Set.of(2)", Set.of(1, 2));
        is("Set.of(3)", Set.of(1, 2, 3));
        is("Set.of(array)", Set.of(twelve));
        is("Set.copyOf", Set.copyOf(new ArrayList<>(List.of(1, 2))));
        is("Map.of()", Map.of());
        is("Map.of(1)", Map.of(1, 1));
        is("Map.of(2)", Map.of(1, 1, 2, 2));
        is("Map.ofEntries()", Map.ofEntries());
        is("Map.ofEntries(1)", Map.ofEntries(Map.entry(1, 1)));
        is("Map.ofEntries(2)", Map.ofEntries(Map.entry(1, 1), Map.entry(2, 2)));
        is("Map.copyOf", Map.copyOf(new HashMap<>(Map.of(1, 1, 2, 2))));
    }

    static void wrappers() {
        ArrayList<String> list = new ArrayList<>(List.of("a"));
        LinkedList<String> linked = new LinkedList<>(list);
        HashSet<String> set = new HashSet<>(list);
        LinkedHashSet<String> ordered = new LinkedHashSet<>(list);
        TreeSet<String> sorted = new TreeSet<>(list);
        HashMap<String, String> map = new HashMap<>(Map.of("a", "b"));
        LinkedHashMap<String, String> orderedMap = new LinkedHashMap<>(map);
        TreeMap<String, String> sortedMap = new TreeMap<>(map);
        Class<String> type = String.class;
        is("EMPTY_SET", Collections.EMPTY_SET);
        is("EMPTY_LIST", Collections.EMPTY_LIST);
        is("EMPTY_MAP", Collections.EMPTY_MAP);
        is("emptySet", Collections.emptySet());
        is("emptySortedSet", Collections.emptySortedSet());
        is("emptyNavigableSet", Collections.emptyNavigableSet());
        is("emptyList", Collections.emptyList());
        is("emptyMap", Collections.emptyMap());
        is("emptySortedMap", Collections.emptySortedMap());
        is("emptyNavigableMap", Collections.emptyNavigableMap());
        is("singleton", Collections.singleton(1));
        is("singletonList", Collections.singletonList(1));
        is("singletonMap", Collections.singletonMap(1, 1));
        is("nCopies(0)", Collections.nCopies(0, 1));
        is("nCopies(3)", Collections.nCopies(3, 1));
        is("unmodifiableCollection", Collections.unmodifiableCollection(list));
        is("unmodifiableSequencedCollection", Collections.unmodifiableSequencedCollection(list));
        is("unmodifiableSet", Collections.unmodifiableSet(set));
        is("unmodifiableSequencedSet", Collections.unmodifiableSequencedSet(ordered));
        is("unmodifiableSortedSet", Collections.unmodifiableSortedSet(sorted));
        is("unmodifiableNavigableSet", Collections.unmodifiableNavigableSet(sorted));
        is("unmodifiableList", Collections.unmodifiableList(list));
        is("unmodifiableList of a linked one", Collections.unmodifiableList(linked));
        is("unmodifiableMap", Collections.unmodifiableMap(map));
        is("unmodifiableSequencedMap", Collections.unmodifiableSequencedMap(orderedMap));
        is("unmodifiableSortedMap", Collections.unmodifiableSortedMap(sortedMap));
        is("unmodifiableNavigableMap", Collections.unmodifiableNavigableMap(sortedMap));
        is("synchronizedCollection", Collections.synchronizedCollection(list));
        is("synchronizedSet", Collections.synchronizedSet(set));
        is("synchronizedSortedSet", Collections.synchronizedSortedSet(sorted));
        is("synchronizedNavigableSet", Collections.synchronizedNavigableSet(sorted));
        is("synchronizedList", Collections.synchronizedList(list));
        is("synchronizedList of a linked one", Collections.synchronizedList(linked));
        is("synchronizedMap", Collections.synchronizedMap(map));
        is("synchronizedSortedMap", Collections.synchronizedSortedMap(sortedMap));
        is("synchronizedNavigableMap", Collections.synchronizedNavigableMap(sortedMap));
        is("checkedCollection", Collections.checkedCollection(list, type));
        is("checkedQueue", Collections.checkedQueue(linked, type));
        is("checkedSet", Collections.checkedSet(set, type));
        is("checkedSortedSet", Collections.checkedSortedSet(sorted, type));
        is("checkedNavigableSet", Collections.checkedNavigableSet(sorted, type));
        is("checkedList", Collections.checkedList(list, type));
        is("checkedList of a linked one", Collections.checkedList(linked, type));
        is("checkedMap", Collections.checkedMap(map, type, type));
        is("checkedSortedMap", Collections.checkedSortedMap(sortedMap, type, type));
        is("checkedNavigableMap", Collections.checkedNavigableMap(sortedMap, type, type));
    }

    static void promised() {
        comparators();
        unmodifiable();
        wrappers();
    }

    static void others() {
        ArrayList<String> list = new ArrayList<>(List.of("a", "b"));
        HashMap<String, String> map = new HashMap<>(Map.of("a", "b"));
        TreeMap<String, String> sortedMap = new TreeMap<>(map);
        LinkedHashMap<String, String> orderedMap = new LinkedHashMap<>(map);
        ConcurrentHashMap<String, String> concurrent = new ConcurrentHashMap<>(map);
        Comparator<String> plain = (a, b) -> 0;
        is("Map.entry", Map.entry(1, 1));
        is("a lambda", plain);
        is("a lambda reversed", plain.reversed());
        is("thenComparing of a lambda", plain.thenComparing(plain));
        is("comparing by a lambda", Comparator.comparing((String s) -> s));
        is("Arrays.asList", Arrays.asList(1, 2));
        is("Arrays.asList reversed", Arrays.asList(1, 2).reversed());
        is("ArrayList.subList", list.subList(0, 1));
        is("ArrayList.reversed", list.reversed());
        is("List.of subList", List.of(1, 2, 3).subList(0, 2));
        is("List.of reversed", List.of(1, 2, 3).reversed());
        is("nCopies subList", Collections.nCopies(3, 1).subList(0, 2));
        is("HashMap.keySet", map.keySet());
        is("HashMap.values", map.values());
        is("HashMap.entrySet", map.entrySet());
        is("a HashMap entry", map.entrySet().iterator().next());
        is("TreeMap.firstEntry", sortedMap.firstEntry());
        is("TreeMap.navigableKeySet", sortedMap.navigableKeySet());
        is("TreeMap.descendingMap", sortedMap.descendingMap());
        is("TreeMap.headMap", sortedMap.headMap("z"));
        is("TreeMap.tailMap", sortedMap.tailMap("a"));
        is("TreeMap.subMap", sortedMap.subMap("a", "z"));
        is("TreeMap.comparator of descendingMap", sortedMap.descendingMap().comparator());
        is("TreeSet.descendingSet", new TreeSet<>(list).descendingSet());
        is("TreeSet.headSet", new TreeSet<>(list).headSet("z"));
        is("LinkedHashMap.reversed", orderedMap.reversed());
        is("LinkedHashSet.reversed", new LinkedHashSet<>(list).reversed());
        is("ConcurrentHashMap.keySet", concurrent.keySet());
        is("ConcurrentHashMap.values", concurrent.values());
        is("ConcurrentHashMap.entrySet", concurrent.entrySet());
        is("ConcurrentHashMap.newKeySet", ConcurrentHashMap.newKeySet());
        is("newSetFromMap", Collections.newSetFromMap(new HashMap<String, Boolean>()));
        is("asLifoQueue", Collections.asLifoQueue(new ArrayDeque<String>()));
        is("unmodifiableMap keySet", Collections.unmodifiableMap(map).keySet());
        is("unmodifiableMap values", Collections.unmodifiableMap(map).values());
        is("unmodifiableMap entrySet", Collections.unmodifiableMap(map).entrySet());
        is("synchronizedMap keySet", Collections.synchronizedMap(map).keySet());
        is("synchronizedMap values", Collections.synchronizedMap(map).values());
        is("synchronizedMap entrySet", Collections.synchronizedMap(map).entrySet());
        is("checkedMap entrySet", Collections.checkedMap(map, String.class, String.class).entrySet());
        is("singletonMap entrySet", Collections.singletonMap(1, 1).entrySet());
        is("Map.of keySet", Map.of(1, 1).keySet());
        is("Map.of values", Map.of(1, 1).values());
        is("Map.of entrySet", Map.of(1, 1, 2, 2).entrySet());
        is("Stream.toList", Stream.of(1, 2).toList());
        is("Stream.toList of none", Stream.of().toList());
        is("Stream.toList with a null", Stream.of(1, null).toList());
        is("toUnmodifiableList", Stream.of(1, 2).collect(Collectors.toUnmodifiableList()));
        is("toUnmodifiableSet", Stream.of(1, 2).collect(Collectors.toUnmodifiableSet()));
        is("EnumSet.of", EnumSet.of(TimeUnit.DAYS));
        is("Random.from", Random.from(new Random(1)));
        is("Optional.of", Optional.of(1));
        is("Collections.enumeration", Collections.enumeration(list));
        is("a list's iterator", list.iterator());
        is("Function.identity", Function.identity());
        is("int[]", new int[0]);
        is("Object[]", new Object[0]);
        is("new Object", new Object());
    }

    /** Views of what the wrappers and the empty map give. */
    static void views() {
        ArrayList<String> list = new ArrayList<>(List.of("a", "b"));
        HashMap<String, String> map = new HashMap<>(Map.of("a", "b"));
        TreeMap<String, String> sortedMap = new TreeMap<>(map);
        SortedSet<String> syncSorted = Collections.synchronizedSortedSet(new TreeSet<>(list));
        NavigableSet<String> syncNavigable = Collections.synchronizedNavigableSet(new TreeSet<>(list));
        SortedSet<String> fixedSorted = Collections.unmodifiableSortedSet(new TreeSet<>(list));
        NavigableSet<String> fixedNavigable = Collections.unmodifiableNavigableSet(new TreeSet<>(list));
        NavigableSet<String> checkedNavigable = Collections.checkedNavigableSet(new TreeSet<>(list), String.class);
        is("synchronizedList subList", Collections.synchronizedList(list).subList(0, 1));
        is("synchronizedList reversed", Collections.synchronizedList(list).reversed());
        is("unmodifiableList subList", Collections.unmodifiableList(list).subList(0, 1));
        is("unmodifiableList reversed", Collections.unmodifiableList(list).reversed());
        is("checkedList subList", Collections.checkedList(list, String.class).subList(0, 1));
        is("checkedList reversed", Collections.checkedList(list, String.class).reversed());
        is("synchronizedSortedSet headSet", syncSorted.headSet("z"));
        is("synchronizedNavigableSet headSet", syncNavigable.headSet("z", true));
        is("synchronizedNavigableSet descendingSet", syncNavigable.descendingSet());
        is("unmodifiableSortedSet headSet", fixedSorted.headSet("z"));
        is("checkedSortedSet reversed", Collections.checkedSortedSet(new TreeSet<>(list), String.class).reversed());
        is("synchronizedNavigableSet reversed", syncNavigable.reversed());
        is("unmodifiableNavigableSet reversed", fixedNavigable.reversed());
        is("synchronizedSortedMap reversed", Collections.synchronizedSortedMap(sortedMap).reversed());
        is("unmodifiableSortedMap reversed", Collections.unmodifiableSortedMap(sortedMap).reversed());
        is("checkedSortedMap reversed", Collections.checkedSortedMap(sortedMap, String.class, String.class).reversed());
        is("unmodifiableNavigableSet headSet", fixedNavigable.headSet("z", true));
        is("unmodifiableNavigableSet descendingSet", fixedNavigable.descendingSet());
        is("checkedNavigableSet headSet", checkedNavigable.headSet("z", true));
        is("checkedNavigableSet descendingSet", checkedNavigable.descendingSet());
        is("synchronizedSortedMap headMap", Collections.synchronizedSortedMap(sortedMap).headMap("z"));
        is("synchronizedNavigableMap descendingMap", Collections.synchronizedNavigableMap(sortedMap).descendingMap());
        is("synchronizedNavigableMap navigableKeySet", Collections.synchronizedNavigableMap(sortedMap).navigableKeySet());
        is("unmodifiableSortedMap headMap", Collections.unmodifiableSortedMap(sortedMap).headMap("z"));
        is("unmodifiableNavigableMap descendingMap", Collections.unmodifiableNavigableMap(sortedMap).descendingMap());
        is("unmodifiableNavigableMap navigableKeySet", Collections.unmodifiableNavigableMap(sortedMap).navigableKeySet());
        is("checkedNavigableMap descendingMap",
                Collections.checkedNavigableMap(sortedMap, String.class, String.class).descendingMap());
        is("checkedNavigableMap navigableKeySet",
                Collections.checkedNavigableMap(sortedMap, String.class, String.class).navigableKeySet());
        is("checkedMap keySet", Collections.checkedMap(map, String.class, String.class).keySet());
        is("checkedMap values", Collections.checkedMap(map, String.class, String.class).values());
        is("emptyMap keySet", Collections.emptyMap().keySet());
        is("emptyMap values", Collections.emptyMap().values());
        is("emptyMap entrySet", Collections.emptyMap().entrySet());
        is("Map.of entrySet of one", Map.of(1, 1).entrySet());
        is("newSequencedSetFromMap", Collections.newSequencedSetFromMap(new LinkedHashMap<String, Boolean>()));
        is("reverseOrder of nullsFirst", Collections.reverseOrder(Comparator.nullsFirst(String.CASE_INSENSITIVE_ORDER)));
    }

    static void clocks() {
        Clock utc = Clock.systemUTC();
        is("Clock.systemUTC", utc);
        is("Clock.system", Clock.system(ZoneOffset.UTC));
        is("Clock.fixed", Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        is("Clock.offset", Clock.offset(utc, Duration.ofSeconds(1)));
        is("Clock.tick", Clock.tick(utc, Duration.ofSeconds(1)));
        is("Clock.tickMillis", Clock.tickMillis(ZoneOffset.UTC));
        is("Clock.tickSeconds", Clock.tickSeconds(ZoneOffset.UTC));
        is("Clock.withZone", utc.withZone(ZoneOffset.ofHours(1)));
        is("InstantSource.system", InstantSource.system());
        is("InstantSource.fixed", InstantSource.fixed(Instant.EPOCH));
        is("InstantSource.offset", InstantSource.offset(InstantSource.system(), Duration.ofSeconds(1)));
        is("InstantSource.tick", InstantSource.tick(InstantSource.system(), Duration.ofSeconds(1)));
        is("InstantSource.withZone", InstantSource.system().withZone(ZoneOffset.UTC));
    }

    /** The documentation leaves these open, and OpenJDK answers the opposite for each. */
    static void differing() {
        is("a TreeMap entry", new TreeMap<>(Map.of("a", "b")).entrySet().iterator().next());
        is("singletonMap keySet", Collections.singletonMap(1, 1).keySet());
        is("singletonMap values", Collections.singletonMap(1, 1).values());
        is("synchronizedSortedSet reversed", Collections.synchronizedSortedSet(new TreeSet<>(Set.of(1))).reversed());
        is("unmodifiableSortedSet reversed", Collections.unmodifiableSortedSet(new TreeSet<>(Set.of(1))).reversed());
        is("partitioningBy", Stream.of(1, 2).collect(Collectors.partitioningBy(i -> i > 1)));
    }

    public static void main(String[] args) {
        if (System.getenv("DIFFERING") != null) {
            differing();
            return;
        }
        promised();
        System.out.println("-- no promise");
        others();
        views();
        clocks();
    }
}
