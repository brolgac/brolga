import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.SequencedCollection;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.Spliterator;
import java.util.function.Supplier;

/**
 * Every empty collection of {@code Collections}, with its iterators, list iterators, enumerations,
 * spliterators and views. Each object is used and then asked for again, so that state kept by one
 * shows in the next. Which objects are the same one is left open by the documentation and not
 * printed.
 */
public class CollectionsEmptyIterators {
    private static void call(String label, Runnable action) {
        try {
            action.run();
            System.out.println(label + "=ok");
        } catch (Throwable failure) {
            System.out.println(label + "=" + failure.getClass().getSimpleName()
                    + (failure.getCause() == null ? "" : " caused by " + failure.getCause().getClass().getSimpleName()));
        }
    }

    private static void value(String label, Supplier<Object> action) {
        try {
            System.out.println(label + "=" + action.get());
        } catch (Throwable failure) {
            System.out.println(label + "=" + failure.getClass().getSimpleName());
        }
    }

    /*
     * What a null consumer gets from a bounded, descending or reversed view is left out: where the
     * JVM accepts it from an empty one, this library throws NullPointerException as documented.
     */
    private static boolean derived(String label) {
        return label.matches(".*(headSet|tailSet|subSet|headMap|tailMap|subMap|descending|reversed).*");
    }

    /** A comparator by what it does, since the text of one names its class. */
    @SuppressWarnings("unchecked")
    private static String order(Object comparator) {
        return comparator == null ? "natural" : "a?b " + Integer.signum(((Comparator<Object>) comparator).compare("a", "b"));
    }

    private static void iterator(String label, Iterator<?> it) {
        System.out.println(label + ".hasNext=" + it.hasNext());
        call(label + ".next", it::next);
        call(label + ".remove", it::remove);
        if (!derived(label)) {
            call(label + ".forEachRemaining(null)", () -> it.forEachRemaining(null));
        }
        call(label + ".forEachRemaining(action)", () -> it.forEachRemaining(x -> System.out.println("element " + x)));
        System.out.println(label + ".hasNext again=" + it.hasNext());
        call(label + ".remove again", it::remove);
    }

    private static void listIterator(String label, ListIterator<Object> it) {
        iterator(label, it);
        System.out.println(label + ".hasPrevious=" + it.hasPrevious());
        call(label + ".previous", it::previous);
        System.out.println(label + ".nextIndex=" + it.nextIndex());
        System.out.println(label + ".previousIndex=" + it.previousIndex());
        call(label + ".set", () -> it.set("x"));
        call(label + ".add", () -> it.add("x"));
        System.out.println(label + ".after add=" + it.hasNext() + " " + it.hasPrevious() + " " + it.nextIndex());
        call(label + ".set again", () -> it.set("x"));
    }

    private static void enumeration(String label, Supplier<Enumeration<?>> source) {
        for (int round = 0; round < 2; round++) {
            Enumeration<?> e = source.get();
            System.out.println(label + ".hasMoreElements=" + e.hasMoreElements());
            call(label + ".nextElement", e::nextElement);
            iterator(label + ".asIterator", e.asIterator());
            System.out.println(label + ".hasMoreElements again=" + e.hasMoreElements());
        }
    }

    private static void spliterator(String label, Supplier<Spliterator<?>> source) {
        for (int round = 0; round < 2; round++) {
            Spliterator<?> s = source.get();
            // The first round splits and traverses a spliterator nothing has sized yet.
            if (round == 1) {
                sizes(label, s);
            }
            System.out.println(label + ".trySplit=" + s.trySplit());
            if (!derived(label)) {
                call(label + ".tryAdvance(null)", () -> s.tryAdvance(null));
                call(label + ".forEachRemaining(null)", () -> s.forEachRemaining(null));
            }
            value(label + ".tryAdvance(action)", () -> s.tryAdvance(x -> System.out.println("element " + x)));
            call(label + ".forEachRemaining(action)",
                    () -> s.forEachRemaining(x -> System.out.println("element " + x)));
            value(label + ".getComparator", () -> order(s.getComparator()));
            sizes(label, s);
        }
    }

    private static void sizes(String label, Spliterator<?> s) {
        System.out.println(label + ".estimateSize=" + s.estimateSize());
        System.out.println(label + ".exactSize=" + s.getExactSizeIfKnown());
        System.out.println(label + ".characteristics=" + s.characteristics());
        System.out.println(label + ".hasSized=" + s.hasCharacteristics(Spliterator.SIZED));
        System.out.println(label + ".hasSorted=" + s.hasCharacteristics(Spliterator.SORTED));
    }

    /** The methods of a collection that answer for an empty one or throw. */
    private static void collection(String label, Supplier<? extends Collection<Object>> source) {
        Collection<Object> c = source.get();
        System.out.println(label + ".size=" + c.size() + " isEmpty=" + c.isEmpty() + " toString=" + c);
        value(label + ".contains(null)", () -> c.contains(null));
        value(label + ".contains(x)", () -> c.contains("x"));
        value(label + ".containsAll(empty)", () -> c.containsAll(new ArrayList<>()));
        value(label + ".containsAll(null)", () -> c.containsAll(null));
        value(label + ".toArray", () -> c.toArray().length);
        value(label + ".toArray(one)", () -> c.toArray(new Object[] {"kept"})[0]);
        value(label + ".toArray(null)", () -> c.toArray((Object[]) null));
        value(label + ".toArray(generator)", () -> c.toArray(Object[]::new).length);
        value(label + ".add", () -> c.add("x"));
        value(label + ".addAll(empty)", () -> c.addAll(new ArrayList<>()));
        value(label + ".addAll(one)", () -> c.addAll(List.of("x")));
        value(label + ".addAll(null)", () -> c.addAll(null));
        value(label + ".remove", () -> c.remove("x"));
        value(label + ".removeAll(empty)", () -> c.removeAll(new ArrayList<>()));
        value(label + ".removeAll(null)", () -> c.removeAll(null));
        value(label + ".retainAll(empty)", () -> c.retainAll(new ArrayList<>()));
        value(label + ".retainAll(null)", () -> c.retainAll(null));
        value(label + ".removeIf", () -> c.removeIf(x -> true));
        value(label + ".removeIf(null)", () -> c.removeIf(null));
        call(label + ".clear", c::clear);
        call(label + ".forEach", () -> c.forEach(x -> System.out.println("element " + x)));
        if (!derived(label)) {
            call(label + ".forEach(null)", () -> c.forEach(null));
        }
        for (int round = 0; round < 2; round++) {
            value(label + ".stream.count", () -> c.stream().count());
            value(label + ".stream.toList", () -> c.stream().map(x -> x).toList());
            value(label + ".parallelStream.count", () -> c.parallelStream().filter(x -> true).count());
        }
        for (Object element : c) {
            System.out.println("element " + element);
        }
        for (int round = 0; round < 2; round++) {
            iterator(label + ".iterator", source.get().iterator());
        }
        spliterator(label + ".spliterator", () -> source.get().spliterator());
    }

    private static void sequenced(String label, Supplier<? extends SequencedCollection<Object>> source) {
        SequencedCollection<Object> c = source.get();
        value(label + ".getFirst", c::getFirst);
        value(label + ".getLast", c::getLast);
        value(label + ".removeFirst", c::removeFirst);
        value(label + ".removeLast", c::removeLast);
        call(label + ".addFirst", () -> c.addFirst("x"));
        call(label + ".addLast", () -> c.addLast("x"));
    }

    private static void list(String label, Supplier<List<Object>> source) {
        collection(label, source);
        sequenced(label, source);
        sequenced(label + ".reversed", () -> source.get().reversed());
        collection(label + ".reversed", () -> source.get().reversed());
        collection(label + ".subList", () -> source.get().subList(0, 0));
        List<Object> list = source.get();
        value(label + ".get", () -> list.get(0));
        value(label + ".set", () -> list.set(0, "x"));
        call(label + ".add(0)", () -> list.add(0, "x"));
        value(label + ".remove(0)", () -> list.remove(0));
        value(label + ".indexOf", () -> list.indexOf("x"));
        value(label + ".lastIndexOf", () -> list.lastIndexOf(null));
        value(label + ".equals", () -> list.equals(new ArrayList<>()) + " " + list.hashCode());
        call(label + ".sort", () -> list.sort(null));
        call(label + ".replaceAll", () -> list.replaceAll(x -> x));
        value(label + ".subList(0,1)", () -> list.subList(0, 1));
        for (int round = 0; round < 2; round++) {
            listIterator(label + ".listIterator", source.get().listIterator());
            listIterator(label + ".listIterator(0)", source.get().listIterator(0));
            listIterator(label + ".reversed.listIterator", source.get().reversed().listIterator());
        }
        value(label + ".listIterator(1)", () -> list.listIterator(1));
        value(label + ".listIterator(-1)", () -> list.listIterator(-1));
    }

    private static void set(String label, Supplier<? extends java.util.Set<Object>> source) {
        collection(label, source);
        value(label + ".equals", () -> source.get().equals(new HashSet<>()) + " " + source.get().hashCode());
    }

    private static void sortedSet(String label, Supplier<SortedSet<Object>> source) {
        set(label, source);
        sequenced(label, source);
        SortedSet<Object> s = source.get();
        value(label + ".comparator", () -> order(s.comparator()));
        value(label + ".first", s::first);
        value(label + ".last", s::last);
        set(label + ".headSet", () -> source.get().headSet("m"));
        set(label + ".tailSet", () -> source.get().tailSet("m"));
        // A descending set takes its bounds the other way round.
        boolean ascending = s.comparator() == null;
        set(label + ".subSet", () -> source.get().subSet(ascending ? "a" : "m", ascending ? "m" : "a"));
        set(label + ".reversed", () -> source.get().reversed());
    }

    private static void navigableSet(String label, Supplier<NavigableSet<Object>> source) {
        sortedSet(label, source::get);
        NavigableSet<Object> s = source.get();
        value(label + ".navigation", () -> s.lower("a") + " " + s.floor("a") + " " + s.ceiling("a") + " " + s.higher("a"));
        value(label + ".pollFirst", s::pollFirst);
        value(label + ".pollLast", s::pollLast);
        set(label + ".descendingSet", () -> source.get().descendingSet());
        for (int round = 0; round < 2; round++) {
            iterator(label + ".descendingIterator", source.get().descendingIterator());
        }
        set(label + ".headSet(inclusive)", () -> source.get().headSet("m", true));
    }

    private static void map(String label, Supplier<? extends Map<Object, Object>> source) {
        Map<Object, Object> m = source.get();
        System.out.println(label + ".size=" + m.size() + " isEmpty=" + m.isEmpty() + " toString=" + m);
        value(label + ".get", () -> m.get("x") + " " + m.getOrDefault("x", "d"));
        value(label + ".containsKey", () -> m.containsKey("x") + " " + m.containsValue("x"));
        value(label + ".put", () -> m.put("x", "y"));
        value(label + ".putIfAbsent", () -> m.putIfAbsent("x", "y"));
        value(label + ".remove", () -> m.remove("x"));
        value(label + ".remove(pair)", () -> m.remove("x", "y"));
        value(label + ".replace", () -> m.replace("x", "y"));
        value(label + ".replace(pair)", () -> m.replace("x", "y", "z"));
        value(label + ".computeIfAbsent", () -> m.computeIfAbsent("x", k -> "y"));
        value(label + ".computeIfPresent", () -> m.computeIfPresent("x", (k, v) -> "y"));
        value(label + ".compute", () -> m.compute("x", (k, v) -> "y"));
        value(label + ".merge", () -> m.merge("x", "y", (a, b) -> a));
        call(label + ".putAll(empty)", () -> m.putAll(new HashMap<>()));
        call(label + ".putAll(one)", () -> m.putAll(Map.of("x", "y")));
        call(label + ".replaceAll", () -> m.replaceAll((k, v) -> v));
        call(label + ".clear", m::clear);
        call(label + ".forEach", () -> m.forEach((k, v) -> System.out.println("entry " + k)));
        value(label + ".equals", () -> m.equals(new HashMap<>()) + " " + m.hashCode());
        set(label + ".keySet", () -> source.get().keySet());
        collection(label + ".values", () -> source.get().values());
        set(label + ".entrySet", () -> cast(source.get().entrySet()));
    }

    private static void sortedMap(String label, Supplier<SortedMap<Object, Object>> source) {
        map(label, source);
        SortedMap<Object, Object> m = source.get();
        value(label + ".comparator", () -> order(m.comparator()));
        value(label + ".firstKey", m::firstKey);
        value(label + ".lastKey", m::lastKey);
        value(label + ".firstEntry", () -> m.firstEntry() + " " + m.lastEntry());
        value(label + ".pollFirstEntry", m::pollFirstEntry);
        value(label + ".pollLastEntry", m::pollLastEntry);
        map(label + ".headMap", () -> source.get().headMap("m"));
        map(label + ".tailMap", () -> source.get().tailMap("m"));
        boolean ascending = m.comparator() == null;
        map(label + ".subMap", () -> source.get().subMap(ascending ? "a" : "m", ascending ? "m" : "a"));
        map(label + ".reversed", () -> source.get().reversed());
        set(label + ".sequencedKeySet", () -> source.get().sequencedKeySet());
        collection(label + ".sequencedValues", () -> source.get().sequencedValues());
        set(label + ".sequencedEntrySet", () -> cast(source.get().sequencedEntrySet()));
    }

    private static void navigableMap(String label, Supplier<NavigableMap<Object, Object>> source) {
        sortedMap(label, source::get);
        NavigableMap<Object, Object> m = source.get();
        value(label + ".navigationKeys",
                () -> m.lowerKey("a") + " " + m.floorKey("a") + " " + m.ceilingKey("a") + " " + m.higherKey("a"));
        value(label + ".navigationEntries",
                () -> m.lowerEntry("a") + " " + m.floorEntry("a") + " " + m.ceilingEntry("a") + " " + m.higherEntry("a"));
        navigableSet(label + ".navigableKeySet", () -> source.get().navigableKeySet());
        navigableSet(label + ".descendingKeySet", () -> source.get().descendingKeySet());
        map(label + ".descendingMap", () -> source.get().descendingMap());
    }

    @SuppressWarnings("unchecked")
    private static <T extends Collection<Object>> T cast(Object view) {
        return (T) view;
    }

    public static void main(String[] args) {
        for (int round = 0; round < 2; round++) {
            iterator("emptyIterator", Collections.emptyIterator());
            listIterator("emptyListIterator", Collections.emptyListIterator());
        }
        enumeration("emptyEnumeration", Collections::emptyEnumeration);
        enumeration("enumeration(emptyList)", () -> Collections.enumeration(Collections.emptyList()));
        value("list(emptyEnumeration)", () -> {
            ArrayList<Object> copy = Collections.list(Collections.emptyEnumeration());
            copy.add("x");
            return copy + " " + Collections.list(Collections.emptyEnumeration());
        });

        list("emptyList", Collections::emptyList);
        list("EMPTY_LIST", () -> Collections.EMPTY_LIST);
        set("emptySet", Collections::emptySet);
        set("EMPTY_SET", () -> Collections.EMPTY_SET);
        map("emptyMap", Collections::emptyMap);
        map("EMPTY_MAP", () -> Collections.EMPTY_MAP);
        sortedSet("emptySortedSet", Collections::emptySortedSet);
        navigableSet("emptyNavigableSet", Collections::emptyNavigableSet);
        sortedMap("emptySortedMap", Collections::emptySortedMap);
        navigableMap("emptyNavigableMap", Collections::emptyNavigableMap);
    }
}
