import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Sorted maps and sets of other classes, and another concurrent map, used through the interfaces
 * a concurrent skip-list map and set implement too. The program makes neither of those, so it
 * links none of them.
 */
public class SortedWithoutSkipList {
    static String use(NavigableMap<String, Integer> map) {
        map.put("b", 2);
        map.put("a", 1);
        map.putAll(Map.of("d", 4, "c", 3));
        map.merge("a", 10, Integer::sum);
        map.keySet().removeIf(key -> key.equals("d"));
        SortedMap<String, Integer> head = map.headMap("c");
        NavigableSet<String> keys = map.descendingKeySet();
        return map + " " + head + " " + keys + " " + map.ceilingKey("bb") + " " + map.pollFirstEntry() + " "
                + map.descendingMap().firstEntry() + " " + map.values().stream().mapToInt(Integer::intValue).sum();
    }

    static String sets(NavigableSet<Integer> set) {
        set.addAll(List.of(3, 1, 2, 5));
        set.headSet(set.first(), true).clear();
        set.tailSet(3, true).remove(3);
        return set + " " + set.descendingSet() + " " + set.higher(1) + " " + set.pollLast() + " " + set.reversed();
    }

    public static void main(String[] args) {
        System.out.println(use(new TreeMap<>()) + ", " + use(new TreeMap<>(Collections.reverseOrder())));
        System.out.println(sets(new TreeSet<>()) + ", " + sets(new TreeSet<>(Collections.reverseOrder())));
        ConcurrentMap<String, Integer> counts = new ConcurrentHashMap<>();
        counts.merge("a", 1, Integer::sum);
        counts.compute("a", (key, old) -> old + 1);
        counts.replaceAll((key, old) -> old * 10);
        System.out.println(counts + " " + counts.getOrDefault("b", 0));
    }
}
