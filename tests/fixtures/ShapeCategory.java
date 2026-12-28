// Every static and default method of Comparator, alone and chained, through every sort of the
// library that takes one.
import java.util.*;
import java.util.function.*;

public class ShapeCategory {
    record Item(int id, long total, double weight, String name) {}

    static final class Own implements Comparator<Item> {
        int sign = 1;
        public int compare(Item a, Item b) { return sign * Integer.compare(a.id, b.id); }
    }

    static Item[] items() {
        Random r = new Random(11);
        Item[] items = new Item[24];
        for (int i = 0; i < items.length; i++)
            items[i] = new Item(i, r.nextInt(5), r.nextInt(3) / 2.0, "n" + r.nextInt(6));
        return items;
    }

    static String ids(Collection<Item> items) {
        StringBuilder b = new StringBuilder();
        for (Item i : items) b.append(' ').append(i == null ? "-" : i.id);
        return b.toString();
    }

    // A priority queue gives elements that compare as equal in no particular order.
    static String drained(PriorityQueue<Item> queue, Comparator<Item> c) {
        List<Item> polled = new ArrayList<>();
        while (!queue.isEmpty()) polled.add(queue.poll());
        List<Integer> out = new ArrayList<>();
        for (int i = 0, j; i < polled.size(); i = j) {
            List<Integer> run = new ArrayList<>();
            for (j = i; j < polled.size() && c.compare(polled.get(i), polled.get(j)) == 0; j++)
                run.add(polled.get(j).id);
            Collections.sort(run);
            out.addAll(run);
        }
        return out.toString();
    }

    static void all(String what, Comparator<Item> c) {
        Item[] a = items();
        Arrays.sort(a, c);
        System.out.println(what + " array" + ids(Arrays.asList(a)));
        a = items();
        Arrays.sort(a, 2, 15, c);
        System.out.println(what + " range" + ids(Arrays.asList(a)));
        List<Item> list = new ArrayList<>(Arrays.asList(items()));
        list.sort(c);
        System.out.println(what + " list" + ids(list));
        list = new LinkedList<>(Arrays.asList(items()));
        Collections.sort(list, c);
        System.out.println(what + " collections" + ids(list));
        System.out.println(what + " stream" + ids(Arrays.stream(items()).sorted(c).toList()));
        TreeMap<Item, Integer> map = new TreeMap<>(c);
        for (Item i : items()) map.merge(i, 1, Integer::sum);
        System.out.println(what + " map" + ids(map.keySet()) + " " + map.values());
        TreeSet<Item> set = new TreeSet<>(c);
        set.addAll(Arrays.asList(items()));
        System.out.println(what + " set" + ids(set));
        PriorityQueue<Item> queue = new PriorityQueue<>(c);
        queue.addAll(Arrays.asList(items()));
        System.out.println(what + " queue " + drained(queue, c));
    }

    static void strings(String what, Comparator<String> c) {
        String[] a = {"b", "a", "d", "c", "a"};
        Arrays.sort(a, c);
        System.out.println(what + " " + Arrays.toString(a));
    }

    static void nullable(String what, Comparator<Item> c) {
        Item[] a = items();
        a[3] = null;
        a[17] = null;
        Arrays.sort(a, c);
        System.out.println(what + ids(Arrays.asList(a)));
    }

    public static void main(String[] args) {
        Function<Item, String> name = Item::name;
        ToIntFunction<Item> id = Item::id;
        ToLongFunction<Item> total = Item::total;
        ToDoubleFunction<Item> weight = Item::weight;
        Comparator<Item> byName = Comparator.comparing(name);
        Comparator<Item> byId = Comparator.comparingInt(id);

        Own first = new Own();
        Comparator<Item> copied = Comparator.comparingDouble(weight).thenComparing(first);
        all("copied then own", copied);
        first.sign = -1;
        all("copied then own changed", copied);
        all("comparing", byName);
        all("comparing with", Comparator.comparing(name, Comparator.reverseOrder()));
        all("comparingInt", byId);
        all("comparingLong", Comparator.comparingLong(total));
        all("comparingDouble", Comparator.comparingDouble(weight));
        all("reversed", byName.reversed());
        all("reversed twice", byName.reversed().reversed());
        all("thenComparing comparator", byName.thenComparing(byId.reversed()));
        all("thenComparing key", byName.thenComparing(Item::total));
        all("thenComparing key with", byName.thenComparing(Item::total, Comparator.reverseOrder()));
        all("thenComparingInt", byName.thenComparingInt(id));
        all("thenComparingLong", byName.thenComparingLong(total));
        all("thenComparingDouble", byName.thenComparingDouble(weight));
        all("reverseOrder of", Collections.reverseOrder(byName.thenComparing(byId)));
        all("chain", Comparator.comparingDouble(weight).thenComparingLong(total).reversed()
                .thenComparing(name).thenComparingInt(id));

        Own own = new Own();
        Comparator<Item> withOwn = byName.thenComparing(own);
        all("then own", withOwn);
        own.sign = -1;
        all("then own changed", withOwn);

        strings("naturalOrder", Comparator.naturalOrder());
        strings("reverseOrder", Comparator.reverseOrder());
        strings("natural reversed", Comparator.<String>naturalOrder().reversed());
        strings("natural then length", Comparator.<String>naturalOrder().thenComparingInt(String::length));
        nullable("nullsFirst", Comparator.nullsFirst(byName));
        nullable("nullsLast", Comparator.nullsLast(byName.thenComparing(byId)));
        nullable("nullsFirst reversed", Comparator.nullsFirst(byId).reversed());
        nullable("nullsLast then", Comparator.nullsLast(byName).thenComparing(Comparator.nullsFirst(byId)));
    }
}
