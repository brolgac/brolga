import java.util.*;

/** Clearing and removing through the range views of TreeMap and TreeSet leaves keys outside the range alone. */
public class TreeMapRangeViews {
    static TreeMap<Integer, String> six() {
        TreeMap<Integer, String> t = new TreeMap<>();
        for (int i = 1; i <= 6; i++) {
            t.put(i, "v" + i);
        }
        return t;
    }

    public static void main(String[] args) {
        TreeMap<Integer, String> t = six();
        t.subMap(2, 4).clear();
        System.out.println("subMap(2, 4).clear: " + t);
        t = six();
        t.subMap(2, false, 5, true).clear();
        System.out.println("subMap(2, false, 5, true).clear: " + t);
        t = six();
        t.headMap(3).clear();
        System.out.println("headMap(3).clear: " + t);
        t = six();
        t.headMap(3, true).clear();
        System.out.println("headMap(3, true).clear: " + t);
        t = six();
        t.tailMap(5).clear();
        System.out.println("tailMap(5).clear: " + t);
        t = six();
        t.tailMap(4, false).clear();
        System.out.println("tailMap(4, false).clear: " + t);
        t = six();
        t.descendingMap().headMap(4).clear();
        System.out.println("descendingMap().headMap(4).clear: " + t);
        t = six();
        t.descendingMap().subMap(5, 2).clear();
        System.out.println("descendingMap().subMap(5, 2).clear: " + t);
        t = six();
        t.subMap(10, 20).clear();
        System.out.println("empty range clear: " + t);
        t = six();
        t.subMap(0, 100).clear();
        System.out.println("whole range clear: " + t);

        t = six();
        t.subMap(2, true, 4, true).keySet().clear();
        System.out.println("subMap keySet().clear: " + t);
        t = six();
        t.subMap(2, true, 4, true).values().clear();
        System.out.println("subMap values().clear: " + t);
        t = six();
        System.out.println("subMap entrySet().removeIf: " + t.subMap(2, 6).entrySet().removeIf(e -> e.getKey() % 2 == 0) + " " + t);
        t = six();
        System.out.println("headMap keySet().removeIf: " + t.headMap(4).keySet().removeIf(k -> true) + " " + t);

        t = six();
        StringBuilder walked = new StringBuilder();
        Iterator<Integer> it = t.subMap(2, 5).keySet().iterator();
        while (it.hasNext()) {
            int k = it.next();
            walked.append(k).append(' ');
            if (k == 3) {
                it.remove();
            }
        }
        System.out.println("iterator remove in range: walked " + walked + "left " + t);
        t = six();
        walked = new StringBuilder();
        Iterator<Map.Entry<Integer, String>> eit = t.descendingMap().subMap(5, true, 2, true).entrySet().iterator();
        while (eit.hasNext()) {
            Map.Entry<Integer, String> e = eit.next();
            walked.append(e.getKey()).append(' ');
            eit.remove();
        }
        System.out.println("descending iterator remove all: walked " + walked + "left " + t);

        t = six();
        SortedMap<Integer, String> view = t.subMap(2, 5);
        view.clear();
        t.put(3, "again");
        t.put(9, "outside");
        System.out.println("view after clear and put: " + view + " size " + view.size() + " map " + t);

        TreeSet<Integer> s = new TreeSet<>(List.of(1, 2, 3, 4, 5, 6));
        s.subSet(2, 4).clear();
        System.out.println("subSet(2, 4).clear: " + s);
        s = new TreeSet<>(List.of(1, 2, 3, 4, 5, 6));
        s.headSet(3, true).clear();
        System.out.println("headSet(3, true).clear: " + s);
        s = new TreeSet<>(List.of(1, 2, 3, 4, 5, 6));
        s.tailSet(4).clear();
        System.out.println("tailSet(4).clear: " + s);
        s = new TreeSet<>(List.of(1, 2, 3, 4, 5, 6));
        s.descendingSet().subSet(5, false, 1, false).clear();
        System.out.println("descendingSet().subSet(5, false, 1, false).clear: " + s);
    }
}
