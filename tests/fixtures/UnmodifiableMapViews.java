import java.util.Collections;
import java.util.NavigableMap;
import java.util.SequencedCollection;
import java.util.SequencedMap;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Supplier;

/** Writes through the sequenced views of unmodifiable sorted, navigable and sequenced maps. */
public class UnmodifiableMapViews {
    static void attempt(String label, Runnable action) {
        try {
            action.run();
            System.out.println(label + " allowed");
        } catch (RuntimeException e) {
            System.out.println(label + " " + e.getClass().getName() + " " + e.getMessage());
        }
    }

    static void view(String label, Supplier<SequencedCollection<?>> view) {
        attempt(label + " removeFirst", () -> view.get().removeFirst());
        attempt(label + " removeLast", () -> view.get().removeLast());
        attempt(label + " reversed removeFirst", () -> view.get().reversed().removeFirst());
        attempt(label + " reversed removeLast", () -> view.get().reversed().removeLast());
        attempt(label + " getFirst", () -> System.out.println(view.get().getFirst()));
        attempt(label + " getLast", () -> System.out.println(view.get().getLast()));
        attempt(label + " reversed getFirst", () -> System.out.println(view.get().reversed().getFirst()));
        attempt(label + " clear", () -> view.get().clear());
        attempt(label + " removeIf", () -> view.get().removeIf(x -> true));
    }

    static void views(String label, SequencedMap<Integer, String> map) {
        view(label + " keys", map::sequencedKeySet);
        view(label + " entries", map::sequencedEntrySet);
        view(label + " values", map::sequencedValues);
        attempt(label + " reversed keys removeFirst", () -> map.reversed().sequencedKeySet().removeFirst());
        attempt(label + " reversed entries removeLast", () -> map.reversed().sequencedEntrySet().removeLast());
        attempt(label + " reversed values removeFirst", () -> map.reversed().sequencedValues().removeFirst());
        attempt(label + " putFirst", () -> map.putFirst(1, "a"));
    }

    static TreeMap<Integer, String> source(boolean full) {
        TreeMap<Integer, String> map = new TreeMap<>();
        if (full) {
            map.put(1, "a");
            map.put(2, "b");
            map.put(3, "c");
        }
        return map;
    }

    public static void main(String[] args) {
        for (boolean full : new boolean[] {false, true}) {
            String name = full ? "full" : "empty";
            SortedMap<Integer, String> sorted = Collections.unmodifiableSortedMap(source(full));
            views(name + " sorted", sorted);
            views(name + " sorted headMap(0)", (SequencedMap<Integer, String>) sorted.headMap(0));
            views(name + " sorted headMap(2)", (SequencedMap<Integer, String>) sorted.headMap(2));
            views(name + " sorted tailMap(99)", (SequencedMap<Integer, String>) sorted.tailMap(99));
            views(name + " sorted tailMap(2)", (SequencedMap<Integer, String>) sorted.tailMap(2));
            views(name + " sorted subMap(5, 6)", (SequencedMap<Integer, String>) sorted.subMap(5, 6));
            views(name + " sorted subMap(1, 3)", (SequencedMap<Integer, String>) sorted.subMap(1, 3));
            views(name + " sorted reversed", sorted.reversed());
            NavigableMap<Integer, String> navigable = Collections.unmodifiableNavigableMap(source(full));
            views(name + " navigable", navigable);
            views(name + " navigable headMap(0, true)", navigable.headMap(0, true));
            views(name + " navigable tailMap(99, true)", navigable.tailMap(99, true));
            views(name + " navigable subMap(5, true, 6, true)", navigable.subMap(5, true, 6, true));
            views(name + " navigable subMap(5, 6)", navigable.subMap(5, 6));
            views(name + " navigable descendingMap", navigable.descendingMap());
            SequencedMap<Integer, String> sequenced = Collections.unmodifiableSequencedMap(source(full));
            views(name + " sequenced", sequenced);
            views(name + " sequenced reversed", sequenced.reversed());
        }
    }
}
