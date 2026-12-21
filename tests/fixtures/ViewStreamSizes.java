import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Set;
import java.util.Spliterator;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which streams of map and set views know their size, shown by the SIZED characteristic and by
 * whether count() runs a peek, and what a tree view's key set does when changed.
 */
public class ViewStreamSizes {
    static <T> void show(String label, Collection<T> view) {
        int[] peeked = {0};
        long count = view.stream().peek(x -> peeked[0]++).count();
        boolean sized = view.stream().spliterator().hasCharacteristics(Spliterator.SIZED);
        System.out.println(label + " | " + (sized ? "sized" : "unsized") + " | peeked " + peeked[0] + " of " + count
                + " | " + view.stream().toList().size() + " " + view.stream().map(x -> x).count());
    }

    static <K, V> void views(String label, Map<K, V> map) {
        show(label + " keys", map.keySet());
        show(label + " values", map.values());
        show(label + " entries", map.entrySet());
    }

    static <K, V> void navigable(String label, NavigableMap<K, V> map) {
        views(label, map);
        show(label + " navigableKeySet", map.navigableKeySet());
        show(label + " descendingKeySet", map.descendingKeySet());
        show(label + " sequencedKeys", map.sequencedKeySet());
        show(label + " sequencedKeys reversed", map.sequencedKeySet().reversed());
        show(label + " sequencedValues", map.sequencedValues());
        show(label + " sequencedEntries", map.sequencedEntrySet());
    }

    static TreeMap<Integer, String> tree() {
        TreeMap<Integer, String> tree = new TreeMap<>();
        for (int i = 0; i < 8; i++) {
            tree.put(i, "v" + i);
        }
        return tree;
    }

    static void treeMaps() {
        TreeMap<Integer, String> tree = tree();
        navigable("tree", tree);
        navigable("head", tree.headMap(5, false));
        navigable("tail", tree.tailMap(2, true));
        navigable("sub", tree.subMap(2, true, 5, true));
        views("headMap(to)", tree.headMap(5));
        views("tailMap(from)", tree.tailMap(2));
        views("subMap(a,b)", tree.subMap(2, 5));
        NavigableMap<Integer, String> descending = tree;
        for (int i = 1; i <= 3; i++) {
            descending = descending.descendingMap();
            navigable("descending " + i, descending);
        }
        navigable("head of descending", tree.descendingMap().headMap(3, true));
        views("reversed", tree.reversed());
        views("reversed twice", tree.reversed().reversed());
        show("head keys reversed", tree.headMap(5, false).navigableKeySet().reversed());
        show("keys descendingSet twice", tree.navigableKeySet().descendingSet().descendingSet());
    }

    static void treeSets() {
        TreeSet<Integer> set = new TreeSet<>(List.of(0, 1, 2, 3, 4, 5, 6, 7));
        show("set", set);
        show("set headSet", set.headSet(5, false));
        show("set tailSet", set.tailSet(2, true));
        show("set subSet", set.subSet(2, true, 5, true));
        show("set headSet(to)", set.headSet(5));
        show("set tailSet(from)", set.tailSet(2));
        show("set subSet(a,b)", set.subSet(2, 5));
        NavigableSet<Integer> descending = set;
        for (int i = 1; i <= 3; i++) {
            descending = descending.descendingSet();
            show("set descending " + i, descending);
        }
        show("set head of descending", set.descendingSet().headSet(3, true));
        show("set reversed", set.reversed());
        show("set reversed twice", set.reversed().reversed());
        show("set head reversed", set.headSet(5, false).reversed());
        show("clone of a view", (TreeSet<?>) ((TreeSet<Integer>) set.headSet(5)).clone());
        show("copy of a view", new TreeSet<>(set.headSet(5)));
    }

    static void concurrentMaps() {
        ConcurrentHashMap<Integer, String> map = new ConcurrentHashMap<>(tree());
        views("concurrent", map);
        show("concurrent keySet(value)", map.keySet("x"));
        Set<Integer> keys = ConcurrentHashMap.newKeySet();
        keys.add(1);
        keys.add(2);
        show("concurrent newKeySet", keys);
    }

    static Set<Integer> filled(Set<Integer> set) {
        set.add(1);
        set.add(2);
        return set;
    }

    static void wrappers() {
        show("newSetFromMap tree", filled(Collections.newSetFromMap(new TreeMap<>())));
        show("newSetFromMap tree view",
                filled(Collections.newSetFromMap(new TreeMap<Integer, Boolean>().headMap(9, true))));
        show("newSetFromMap hash", filled(Collections.newSetFromMap(new HashMap<>())));
        show("newSetFromMap linked", filled(Collections.newSetFromMap(new LinkedHashMap<>())));
        show("newSetFromMap concurrent", filled(Collections.newSetFromMap(new ConcurrentHashMap<>())));
        TreeMap<Integer, String> tree = tree();
        show("synchronizedSet of a view", Collections.synchronizedSet(new TreeSet<>(tree.keySet()).headSet(5)));
        views("synchronizedMap of a view", Collections.synchronizedMap(tree.headMap(5)));
        views("synchronizedMap of concurrent", Collections.synchronizedMap(new ConcurrentHashMap<>(tree)));
    }

    static void attempt(String label, Runnable action) {
        try {
            action.run();
            System.out.println(label + " ran");
        } catch (RuntimeException e) {
            System.out.println(label + " threw " + e.getClass().getSimpleName());
        }
    }

    static void changes() {
        TreeMap<Integer, String> tree = tree();
        NavigableMap<Integer, String> view = tree.subMap(1, true, 6, true);
        Set<Integer> keys = view.keySet();
        System.out.println("keySet is navigableKeySet " + (keys == view.navigableKeySet()) + " " + keys);
        System.out.println(keys.contains(3) + " " + keys.contains(7) + " " + keys.size() + " " + keys.hashCode());
        System.out.println("remove " + keys.remove(2) + " " + keys.remove(7) + " " + keys.remove(2) + " " + tree);
        attempt("add", () -> keys.add(4));
        Iterator<Integer> it = keys.iterator();
        attempt("remove before next", it::remove);
        System.out.println("next " + it.next());
        it.remove();
        attempt("remove twice", it::remove);
        System.out.println(tree + " " + keys);
        System.out.println(keys.removeIf(k -> k == 4) + " " + tree);
        System.out.println(keys.removeAll(List.of(3, 7)) + " " + tree);
        System.out.println(keys.retainAll(List.of(5)) + " " + tree + " " + keys.equals(Set.of(5)));
        attempt("next past the end", () -> {
            Iterator<Integer> end = keys.iterator();
            end.next();
            end.next();
        });
        attempt("change while iterating", () -> {
            for (Integer k : view.keySet()) {
                tree.put(3, "again");
            }
        });
        view.sequencedKeySet().removeFirst();
        System.out.println(tree + " " + view.keySet());
        view.keySet().clear();
        System.out.println(tree + " " + view.isEmpty());

        List<Integer> seen = new ArrayList<>();
        tree().descendingMap().headMap(4, true).keySet().forEach(seen::add);
        System.out.println(seen);
    }

    public static void main(String[] args) {
        treeMaps();
        treeSets();
        concurrentMaps();
        wrappers();
        changes();
    }
}
