import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.PriorityQueue;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;

// Sorted maps and sets with natural order and with comparators, priority queues, comparator
// combinators, and the enum collections.
public class UtilSorted {
    enum Color { RED, ORANGE, YELLOW, GREEN, BLUE, INDIGO, VIOLET }

    record Person(String name, int age) {}

    static void t(String label, Runnable r) {
        try {
            r.run();
            System.out.println(label + ": ok");
        } catch (NullPointerException e) {
            System.out.println(label + ": " + e.getClass().getName());
        } catch (RuntimeException e) {
            System.out.println(label + ": " + e);
        }
    }

    static void treeMaps() {
        TreeMap<Integer, String> m = new TreeMap<>();
        for (int i = 0; i < 20; i++) {
            m.put(i * 7 % 23, "v" + i);
        }
        System.out.println(m);
        System.out.println(m.firstKey() + " " + m.lastKey() + " " + m.firstEntry() + " " + m.lastEntry());
        System.out.println(m.floorKey(10) + " " + m.ceilingKey(10) + " " + m.lowerKey(7) + " " + m.higherKey(7) + " " + m.floorEntry(-1) + " " + m.ceilingEntry(100));
        System.out.println(m.headMap(8) + " " + m.headMap(8, true) + " " + m.tailMap(15) + " " + m.tailMap(15, false));
        SortedMap<Integer, String> sub = m.subMap(5, 12);
        NavigableMap<Integer, String> nsub = m.subMap(5, false, 12, true);
        System.out.println(sub + " " + nsub + " " + nsub.descendingMap() + " " + m.descendingKeySet());
        sub.put(6, "six");
        sub.remove(7);
        System.out.println(m.get(6) + " " + m.containsKey(7) + " " + sub.size() + " " + nsub.firstKey());
        System.out.println(m.pollFirstEntry() + " " + m.pollLastEntry() + " " + m.size());
        Iterator<Map.Entry<Integer, String>> it = m.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, String> e = it.next();
            if (e.getKey() % 3 == 0) {
                it.remove();
            } else {
                e.setValue(e.getValue() + "*");
            }
        }
        System.out.println(m + " " + m.hashCode() + " " + m.equals(new TreeMap<>(m)));
        System.out.println(m.navigableKeySet().headSet(10) + " " + m.values() + " " + m.reversed());
        m.merge(4, "!", (a, b) -> a + b);
        m.computeIfAbsent(100, k -> "hundred");
        m.compute(4, (k, v) -> v + "?");
        m.putIfAbsent(1, "one");
        System.out.println(m + " " + m.getOrDefault(-5, "none"));

        TreeMap<String, Integer> byLength = new TreeMap<>(Comparator.comparing(String::length).thenComparing(Comparator.reverseOrder()));
        for (String s : new String[] {"kiwi", "fig", "banana", "apple", "date", "pear", "plum"}) {
            byLength.put(s, s.length());
        }
        System.out.println(byLength + " " + byLength.comparator().compare("ab", "abc"));
        TreeMap<String, Integer> copy = new TreeMap<>(byLength);
        copy.put("zz", 2);
        System.out.println(copy.firstKey() + " " + copy.size() + " " + new TreeMap<>(Map.of("b", 1, "a", 2)));
        @SuppressWarnings("unchecked")
        TreeMap<Integer, String> clone = (TreeMap<Integer, String>) m.clone();
        clone.clear();
        System.out.println(clone + " " + m.size());
    }

    static void treeSets() {
        TreeSet<String> s = new TreeSet<>(List.of("delta", "alpha", "echo", "bravo", "charlie", "foxtrot"));
        System.out.println(s + " " + s.first() + " " + s.last() + " " + s.floor("c") + " " + s.ceiling("c") + " " + s.lower("alpha") + " " + s.higher("foxtrot"));
        System.out.println(s.headSet("charlie") + " " + s.tailSet("delta") + " " + s.subSet("b", "e") + " " + s.descendingSet());
        NavigableSet<String> view = s.subSet("bravo", true, "echo", true);
        view.add("cobra");
        view.remove("delta");
        System.out.println(s + " " + view + " " + view.pollFirst() + " " + view.pollLast() + " " + s);
        TreeSet<Integer> rev = new TreeSet<>(Collections.reverseOrder());
        for (int i = 0; i < 10; i++) {
            rev.add(i * i % 11);
        }
        System.out.println(rev + " " + rev.headSet(4) + " " + rev.reversed() + " " + rev.contains(9));
        Iterator<Integer> di = rev.descendingIterator();
        StringBuilder sb = new StringBuilder();
        while (di.hasNext()) {
            sb.append(di.next()).append(' ');
        }
        System.out.println(sb + "" + rev.removeIf(x -> x > 4) + " " + rev);
    }

    static void priorityQueues() {
        PriorityQueue<Integer> pq = new PriorityQueue<>();
        for (int i = 0; i < 15; i++) {
            pq.offer(i * 11 % 17);
        }
        System.out.println(pq.peek() + " " + pq.size() + " " + pq);
        pq.remove(9);
        pq.removeIf(x -> x % 5 == 0);
        System.out.println(pq + " " + new PriorityQueue<>(List.of(9, 4, 7, 1, 8, 2, 6, 3, 5)) + " " + new PriorityQueue<>(new java.util.TreeSet<>(List.of(5, 3, 8))));
        StringBuilder sb = new StringBuilder();
        while (!pq.isEmpty()) {
            sb.append(pq.poll()).append(' ');
        }
        System.out.println(sb);
        PriorityQueue<Person> people = new PriorityQueue<>(Comparator.comparingInt(Person::age).thenComparing(Person::name, Comparator.reverseOrder()));
        people.add(new Person("ann", 30));
        people.add(new Person("bob", 25));
        people.add(new Person("cid", 30));
        people.add(new Person("dee", 20));
        people.remove(new Person("bob", 25));
        sb = new StringBuilder();
        while (!people.isEmpty()) {
            sb.append(people.remove()).append(' ');
        }
        System.out.println(sb + "" + people.poll());
        for (int mod = 2; mod <= 5; mod++) {
            PriorityQueue<Integer> heap = new PriorityQueue<>(List.of(1, 10, 2, 11, 12, 3, 4, 13, 14, 15, 16, 5, 6, 7, 8));
            StringBuilder seen = new StringBuilder();
            for (Iterator<Integer> hi = heap.iterator(); hi.hasNext();) {
                int v = hi.next();
                seen.append(v).append(' ');
                if (v % mod == 0) {
                    hi.remove();
                }
            }
            System.out.println(seen + "| " + heap + " " + heap.size());
        }
        PriorityQueue<Person> ties = new PriorityQueue<>(Comparator.comparingInt(Person::age));
        for (String name : new String[] {"a", "b", "c", "d", "e", "f", "g"}) {
            ties.add(new Person(name, name.charAt(0) % 3));
        }
        ties.poll();
        ties.remove(new Person("d", 'd' % 3));
        System.out.println(ties + " " + new PriorityQueue<>(ties) + " " + java.util.Arrays.toString(ties.toArray(new Person[0])));
        PriorityQueue<Integer> bulk = new PriorityQueue<>(List.of(8, 3, 9, 1, 7, 2, 6, 4, 5));
        System.out.println(bulk.removeAll(List.of(1, 9)) + " " + bulk + " " + bulk.retainAll(List.of(2, 3, 4, 5, 6)) + " " + bulk + " " + bulk.removeIf(x -> x > 100) + " " + bulk);
        StringBuilder each = new StringBuilder();
        bulk.forEach(each::append);
        System.out.println(each);
        t("pq removeIf cme", () -> {
            Iterator<Integer> open = bulk.iterator();
            bulk.removeIf(x -> x > 100);
            open.next();
        });
        t("pq iterator remove twice", () -> {
            Iterator<Integer> open = bulk.iterator();
            open.next();
            open.remove();
            open.remove();
        });
        PriorityQueue<String> fromList = new PriorityQueue<>(List.of("m", "c", "x", "a"));
        System.out.println(fromList.poll() + fromList.poll() + " " + fromList.contains("x") + " " + fromList.comparator());
    }

    static void comparators() {
        List<Person> people = new ArrayList<>(List.of(new Person("zed", 40), new Person("amy", 25), new Person("bea", 40), new Person("cal", 25)));
        people.sort(Comparator.comparing(Person::age));
        System.out.println(people);
        people.sort(Comparator.comparing(Person::age).reversed().thenComparing(Person::name));
        System.out.println(people);
        people.sort(Comparator.comparing(Person::name, Comparator.reverseOrder()));
        System.out.println(people);
        List<String> withNulls = new ArrayList<>(java.util.Arrays.asList("b", null, "a", null, "c"));
        withNulls.sort(Comparator.nullsFirst(Comparator.naturalOrder()));
        System.out.println(withNulls);
        withNulls.sort(Comparator.nullsLast(Comparator.<String>reverseOrder()));
        System.out.println(withNulls);
        Comparator<String> natural = Comparator.naturalOrder();
        System.out.println(natural.compare("a", "b") + " " + natural.reversed().compare("a", "b") + " " + Collections.reverseOrder(natural).compare("a", "b")
            + " " + Comparator.comparingLong(String::length).compare("aa", "b") + " " + Comparator.comparingDouble(String::length).compare("a", "bb"));
        System.out.println(Comparator.<Integer>naturalOrder().thenComparingInt(x -> -x).compare(1, 1)
            + " " + Collections.max(List.of("pear", "fig", "banana"), Comparator.comparing(String::length)));
    }

    static void enumCollections() {
        EnumSet<Color> warm = EnumSet.of(Color.YELLOW, Color.RED, Color.ORANGE);
        EnumSet<Color> cool = EnumSet.complementOf(warm);
        System.out.println(warm + " " + cool + " " + EnumSet.range(Color.ORANGE, Color.BLUE) + " " + EnumSet.allOf(Color.class).size() + " " + EnumSet.noneOf(Color.class));
        warm.add(Color.VIOLET);
        warm.remove(Color.RED);
        System.out.println(warm + " " + warm.contains(Color.ORANGE) + " " + warm.containsAll(EnumSet.of(Color.ORANGE, Color.YELLOW)) + " " + EnumSet.copyOf(List.of(Color.BLUE, Color.RED)));
        EnumMap<Color, Integer> lengths = new EnumMap<>(Color.class);
        for (Color c : Color.values()) {
            if (c.ordinal() % 2 == 0) {
                lengths.put(c, c.name().length());
            }
        }
        lengths.put(Color.ORANGE, 0);
        lengths.remove(Color.BLUE);
        System.out.println(lengths + " " + lengths.keySet() + " " + lengths.values() + " " + lengths.containsKey(Color.GREEN) + " " + lengths.get(Color.INDIGO));
        System.out.println(lengths.equals(new java.util.HashMap<>(lengths)) + " " + Color.BLUE.getDeclaringClass().getSimpleName());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void failures() {
        TreeMap<Integer, String> m = new TreeMap<>(Map.of(1, "a", 5, "e", 9, "i"));
        t("tree null key", () -> m.put(null, "x"));
        t("tree get null", () -> m.get(null));
        t("tree empty firstKey", () -> new TreeMap<Integer, Integer>().firstKey());
        t("tree empty lastKey", () -> new TreeMap<Integer, Integer>().lastKey());
        t("tree empty firstEntry", () -> System.out.println(new TreeMap<Integer, Integer>().firstEntry()));
        t("subMap order", () -> m.subMap(9, 1));
        t("subMap out of range", () -> m.subMap(2, 6).put(7, "g"));
        t("headMap out of range", () -> m.headMap(5).put(5, "x"));
        t("tree cme", () -> {
            for (Integer k : m.keySet()) {
                m.put(k + 100, "z");
            }
        });
        t("entry setValue on view", () -> m.firstEntry().setValue("q"));
        t("treeset first", () -> new TreeSet<Integer>().first());
        t("treeset add null", () -> new TreeSet<Integer>().add(null));
        t("treeset addFirst", () -> new TreeSet<Integer>().addFirst(1));
        t("pq null", () -> new PriorityQueue<Integer>().add(null));
        t("pq remove", () -> new PriorityQueue<Integer>().remove());
        t("pq element", () -> new PriorityQueue<Integer>().element());
        t("pq capacity", () -> new PriorityQueue<Integer>(0));
        t("pq iterator", () -> new PriorityQueue<Integer>().iterator().next());
        t("enum range", () -> EnumSet.range(Color.BLUE, Color.RED));
        t("enum null", () -> EnumSet.of(Color.RED).add(null));
        t("enummap null", () -> new EnumMap<Color, Integer>(Color.class).put(null, 1));
        t("enumset copyOf empty", () -> EnumSet.copyOf(new ArrayList<Color>()));
        t("max empty", () -> Collections.max(new TreeSet<Integer>()));
    }

    public static void main(String[] args) {
        treeMaps();
        treeSets();
        priorityQueues();
        comparators();
        enumCollections();
        failures();
    }
}
