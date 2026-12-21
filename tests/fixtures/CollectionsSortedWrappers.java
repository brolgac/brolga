import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.Spliterator;
import java.util.TreeMap;
import java.util.TreeSet;

/** unmodifiableNavigableSet, unmodifiableNavigableMap and synchronizedSortedSet. */
public class CollectionsSortedWrappers {
    static void refused(String label, Runnable action) {
        try {
            action.run();
            System.out.println(label + " allowed");
        } catch (RuntimeException e) {
            System.out.println(label + " " + e.getClass().getSimpleName());
        }
    }

    static void describe(String label, Object view) {
        System.out.println(label + " " + view + (view instanceof NavigableSet ? " navigable set" : "")
                + (view instanceof NavigableMap ? " navigable map" : ""));
    }

    static void set(String label, NavigableSet<Integer> view) {
        describe(label, view);
        if (view.isEmpty()) {
            return;
        }
        System.out.println("  " + view.lower(3) + " " + view.floor(3) + " " + view.ceiling(3) + " " + view.higher(3)
                + " " + view.first() + " " + view.last() + " " + view.getFirst() + " " + view.getLast());
        refused("  add", () -> view.add(9));
        refused("  remove", () -> view.remove(1));
        refused("  remove absent", () -> view.remove(99));
        refused("  pollFirst", () -> view.pollFirst());
        refused("  pollLast", () -> view.pollLast());
        refused("  removeFirst", () -> view.removeFirst());
        refused("  removeLast", () -> view.removeLast());
        refused("  addFirst", () -> view.addFirst(0));
        refused("  addLast", () -> view.addLast(0));
        refused("  removeIf", () -> view.removeIf(i -> i > 0));
        refused("  clear", () -> view.clear());
        refused("  iterator", () -> {
            Iterator<Integer> it = view.iterator();
            it.next();
            it.remove();
        });
        refused("  descendingIterator", () -> {
            Iterator<Integer> it = view.descendingIterator();
            it.next();
            it.remove();
        });
    }

    static void sortedView(String label, SortedMap<Integer, String> view) {
        describe(label, view);
        refused("  put", () -> view.put(9, "i"));
        refused("  entrySet.setValue", () -> view.entrySet().iterator().next().setValue("x"));
    }

    static void plain(String label, SortedSet<Integer> view) {
        describe(label, view);
        refused("  add", () -> view.add(9));
        refused("  removeFirst", () -> view.removeFirst());
    }

    static void map(String label, NavigableMap<Integer, String> view) {
        describe(label, view);
        if (view.isEmpty()) {
            System.out.println("  " + view.firstEntry() + " " + view.lowerEntry(3) + " " + view.floorKey(3));
            return;
        }
        System.out.println("  " + view.lowerEntry(3) + " " + view.floorEntry(3) + " " + view.ceilingEntry(3) + " "
                + view.higherEntry(3) + " " + view.firstEntry() + " " + view.lastEntry());
        System.out.println("  " + view.lowerKey(3) + " " + view.floorKey(3) + " " + view.ceilingKey(3) + " "
                + view.higherKey(3) + " " + view.firstKey() + " " + view.lastKey() + " " + view.get(view.firstKey()));
        refused("  put", () -> view.put(9, "i"));
        refused("  putFirst", () -> view.putFirst(0, "z"));
        refused("  putLast", () -> view.putLast(9, "z"));
        refused("  remove", () -> view.remove(1));
        refused("  pollFirstEntry", () -> view.pollFirstEntry());
        refused("  pollLastEntry", () -> view.pollLastEntry());
        refused("  merge", () -> view.merge(1, "x", String::concat));
        refused("  computeIfAbsent", () -> view.computeIfAbsent(9, k -> "i"));
        refused("  clear", () -> view.clear());
        refused("  firstEntry.setValue", () -> view.firstEntry().setValue("x"));
        refused("  lowerEntry.setValue", () -> view.lowerEntry(3).setValue("x"));
        refused("  floorEntry.setValue", () -> view.floorEntry(3).setValue("x"));
        refused("  ceilingEntry.setValue", () -> view.ceilingEntry(3).setValue("x"));
        refused("  higherEntry.setValue", () -> view.higherEntry(3).setValue("x"));
        refused("  lastEntry.setValue", () -> view.lastEntry().setValue("x"));
        refused("  entrySet.setValue", () -> view.entrySet().iterator().next().setValue("x"));
        refused("  stream setValue", () -> view.entrySet().stream().forEach(e -> e.setValue("x")));
        refused("  keySet.remove", () -> view.keySet().remove(1));
        refused("  values.clear", () -> view.values().clear());
        refused("  navigableKeySet.pollFirst", () -> view.navigableKeySet().pollFirst());
        refused("  descendingKeySet.remove", () -> view.descendingKeySet().remove(1));
    }

    public static void main(String[] args) {
        TreeSet<Integer> backing = new TreeSet<>(List.of(1, 2, 3, 4, 5));
        NavigableSet<Integer> readOnly = Collections.unmodifiableNavigableSet(backing);
        set("set", readOnly);
        set("descendingSet", readOnly.descendingSet());
        set("reversed", readOnly.reversed());
        set("subSet", readOnly.subSet(2, true, 4, true));
        set("headSet", readOnly.headSet(4, false));
        set("tailSet", readOnly.tailSet(2, false));
        plain("subSet of two", readOnly.subSet(2, 5));
        plain("headSet of one", readOnly.headSet(4));
        plain("tailSet of one", readOnly.tailSet(2));
        backing.add(6);
        System.out.println("backing added " + readOnly + " " + readOnly.size() + " " + readOnly.contains(6)
                + " " + readOnly.equals(backing) + " " + (readOnly.hashCode() == backing.hashCode()));
        System.out.println(readOnly.stream().map(i -> i * 2).toList() + " " + readOnly.parallelStream().count()
                + " " + readOnly.spliterator().characteristics() + " " + readOnly.comparator());
        List<Integer> split = new ArrayList<>();
        readOnly.spliterator().forEachRemaining(split::add);
        System.out.println(split);
        refused("null set", () -> Collections.unmodifiableNavigableSet(null));
        refused("null map", () -> Collections.unmodifiableNavigableMap(null));
        refused("null sorted set", () -> Collections.synchronizedSortedSet(null));
        System.out.println(Collections.unmodifiableNavigableSet(new TreeSet<Integer>()) + " "
                + Collections.unmodifiableNavigableSet(new TreeSet<>(Comparator.<Integer>reverseOrder())).descendingSet());

        TreeMap<Integer, String> source = new TreeMap<>(Map.of(1, "a", 2, "b", 3, "c", 4, "d", 5, "e"));
        NavigableMap<Integer, String> view = Collections.unmodifiableNavigableMap(source);
        map("map", view);
        map("descendingMap", view.descendingMap());
        map("reversed", view.reversed());
        map("subMap", view.subMap(2, true, 4, true));
        map("headMap", view.headMap(4, true));
        map("tailMap", view.tailMap(2, true));
        sortedView("subMap of two", view.subMap(2, 5));
        sortedView("headMap of one", view.headMap(4));
        sortedView("tailMap of one", view.tailMap(2));
        map("empty", Collections.unmodifiableNavigableMap(new TreeMap<Integer, String>()));
        set("navigableKeySet", view.navigableKeySet());
        set("descendingKeySet", view.descendingKeySet());
        describe("keySet", view.keySet());
        describe("values", view.values());
        describe("sequencedKeySet", view.sequencedKeySet());
        source.put(6, "f");
        System.out.println("backing added " + view + " " + view.navigableKeySet() + " " + view.equals(source)
                + " " + view.entrySet().stream().map(String::valueOf).toList() + " " + view.comparator());

        TreeSet<Integer> items = new TreeSet<>(List.of(3, 1, 2));
        SortedSet<Integer> locked = Collections.synchronizedSortedSet(items);
        System.out.println(locked + " " + locked.first() + " " + locked.last() + " " + locked.comparator()
                + " " + locked.getFirst() + " " + locked.getLast());
        locked.add(4);
        locked.remove(1);
        SortedSet<Integer> sub = locked.subSet(2, 4);
        SortedSet<Integer> head = locked.headSet(3);
        SortedSet<Integer> tail = locked.tailSet(3);
        System.out.println(items + " " + sub + " " + head + " " + tail + " " + locked.reversed() + " "
                + locked.reversed().first());
        tail.add(9);
        sub.remove(2);
        System.out.println(items + " " + locked.equals(items) + " " + (locked.hashCode() == items.hashCode())
                + " " + locked.stream().toList() + " " + sub.stream().toList() + " "
                + locked.spliterator().characteristics());
        System.out.println(locked.removeFirst() + " " + locked.removeLast() + " " + items);
        refused("outside subSet", () -> sub.add(7));
        refused("addFirst", () -> locked.addFirst(0));
        System.out.println((Collections.synchronizedSortedSet(new TreeSet<Integer>()) instanceof NavigableSet)
                + " " + (locked.spliterator().hasCharacteristics(Spliterator.SORTED)));
    }
}
