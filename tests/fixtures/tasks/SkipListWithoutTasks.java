import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ConcurrentSkipListSet;

/**
 * A concurrent skip-list map and set in a program that starts no thread: nothing in them waits
 * or asks which thread runs, so the program links none of the scheduler.
 */
public class SkipListWithoutTasks {
    static int steps;

    /** Counts a step of a walk, which fails once it has taken more than any here needs. */
    static void step() {
        if (++steps > 100) {
            throw new AssertionError("a walk took more than 100 steps");
        }
    }

    public static void main(String[] args) {
        ConcurrentSkipListMap<String, Integer> map = new ConcurrentSkipListMap<>();
        for (String word : List.of("pear", "apple", "fig", "plum", "cherry")) {
            map.merge(word, word.length(), Integer::sum);
        }
        map.compute("fig", (key, old) -> {
            step();
            map.remove("plum");
            return old + 1;
        });
        ConcurrentNavigableMap<String, Integer> range = map.subMap("b", "q");
        for (Map.Entry<String, Integer> e : range.entrySet()) {
            step();
            if (e.getKey().startsWith("c")) {
                map.put("date", 4);
                map.remove("fig");
            }
        }
        range.descendingMap().pollFirstEntry();
        System.out.println(map + " " + range.descendingMap() + " " + map.ceilingKey("b") + " " + map.size() + " "
                + map.values().stream().mapToInt(Integer::intValue).sum());

        NavigableSet<Integer> set = new ConcurrentSkipListSet<>(map.values());
        set.addAll(List.of(9, 1, 7));
        Iterator<Integer> it = set.descendingIterator();
        it.next();
        set.removeIf(e -> {
            step();
            if (e < 10) {
                set.add(e + 10);
            }
            return e % 2 == 1;
        });
        it.remove();
        NavigableSet<Integer> head = set.headSet(15, true).descendingSet();
        System.out.println(set + " " + head + " " + head.pollFirst() + " " + set.first() + " " + it.hasNext() + " "
                + set.stream().count());
    }
}
