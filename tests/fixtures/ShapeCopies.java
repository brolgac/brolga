// Sorts with composed comparators, for which the optimizer copies the sorting method. The
// four chains of `main` are the ones that get copies; together they use every method of
// Comparator that composes.
import java.io.Serializable;
import java.util.*;
import java.util.function.*;

public class ShapeCopies {
    record Item(int id, long total, double weight, String name) {}

    static int calls;
    static long seen;

    static void note(int which, Item i) {
        calls++;
        seen = seen * 31 + which * 100 + i.id;
    }

    static long total(Item i) { note(1, i); return i.total; }
    static int id(Item i) { note(2, i); return i.id; }
    static double weight(Item i) { note(3, i); return i.weight; }
    static String name(Item i) { note(4, i); return i.name; }

    // Not a lambda, so a sort by it takes the sorting method as it is.
    static final class Holder implements Comparator<Item> {
        Comparator<Item> inner;
        Holder(Comparator<Item> inner) { this.inner = inner; }
        public int compare(Item a, Item b) { return inner.compare(a, b); }
    }

    static final Comparator<Item> STORED =
            Comparator.comparingLong(ShapeCopies::total).reversed().thenComparingInt(ShapeCopies::id);

    static Item[] items() {
        Random r = new Random(7);
        Item[] items = new Item[40];
        for (int i = 0; i < items.length; i++)
            items[i] = new Item(i, r.nextInt(6), r.nextInt(3) / 4.0, "n" + r.nextInt(9));
        return items;
    }

    static void show(String what, Item[] items) {
        StringBuilder b = new StringBuilder(what);
        for (Item i : items) b.append(' ').append(i == null ? "-" : i.id);
        System.out.println(b);
    }

    // The keys are asked for as often, and in the same order, as by the sorting method as it is.
    static void sorts(String what, Comparator<Item> c, boolean nulls) {
        for (int size : new int[] {0, 1, 2, 5, 40}) {
            Item[] a = Arrays.copyOf(items(), size);
            if (nulls && size > 4) a[4] = null;
            Item[] b = a.clone();
            calls = 0;
            seen = 0;
            Arrays.sort(a, c);
            int copied = calls;
            long order = seen;
            calls = 0;
            seen = 0;
            Arrays.sort(b, new Holder(c));
            show(what + " " + size, a);
            System.out.println(what + " same " + Arrays.equals(a, b) + " " + (copied == calls)
                    + " " + (order == seen));
        }
        Item[] a = items();
        Arrays.sort(a, 3, 20, c);
        show(what + " range", a);
        List<Item> list = new ArrayList<>(Arrays.asList(items()));
        list.sort(c);
        show(what + " list", list.toArray(new Item[0]));
        Collections.sort(list, c);
        show(what + " collections", list.toArray(new Item[0]));
        show(what + " stream", Arrays.stream(items()).sorted(c).toArray(Item[]::new));
    }

    static void fails(String what, Runnable r) {
        try {
            r.run();
            System.out.println(what + " returned");
        } catch (RuntimeException e) {
            System.out.println(what + " " + e.getClass().getName());
        }
    }

    public static void main(String[] args) {
        Comparator<Item> numbers = Comparator.comparingInt((Item i) -> id(i) % 3).reversed()
                .thenComparingLong(ShapeCopies::total)
                .thenComparingDouble(ShapeCopies::weight)
                .thenComparingInt(ShapeCopies::id);
        Comparator<Item> keys = Comparator
                .comparing(ShapeCopies::name, Comparator.nullsFirst(Comparator.<String>reverseOrder()))
                .thenComparing(ShapeCopies::total, Comparator.naturalOrder())
                .thenComparing(ShapeCopies::id);
        Comparator<Item> nulls = Comparator.nullsLast(
                Comparator.comparingDouble(ShapeCopies::weight)
                        .thenComparing(Comparator.comparingLong(ShapeCopies::total)));
        // Serializable, and two comparators of one class holding different extractors.
        Comparator<Item> serial = (Comparator<Item> & Serializable) (a, b) -> id(b) - id(a);
        Comparator<Item> nested = Comparator.comparing(ShapeCopies::name)
                .thenComparing(Comparator.comparingInt((Item i) -> id(i) % 2).reversed())
                .thenComparing(serial)
                .reversed();
        Comparator<Item> byName = Comparator.comparing(ShapeCopies::name);

        sorts("numbers", numbers, false);
        sorts("keys", keys, false);
        sorts("nulls", nulls, true);
        sorts("nested", nested, false);
        System.out.println(serial instanceof Serializable);
        // One more than there are copies for.
        sorts("stored", STORED, false);
        sorts("stored again", STORED, false);
        sorts("chosen", args.length == 0 ? keys : numbers, false);

        Holder h = new Holder(numbers);
        sorts("holder", h, false);
        h.inner = keys;
        sorts("replaced", h, false);
        fails("empty", () -> Arrays.sort(items(), new Holder(null)));
        fails("null element", () -> {
            Item[] a = items();
            a[9] = null;
            Arrays.sort(a, numbers);
        });
        fails("null key", () -> {
            Item[] a = items();
            a[1] = new Item(1, 0, 0, null);
            Arrays.sort(a, byName.thenComparingInt(ShapeCopies::id));
        });
    }
}
