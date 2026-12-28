// Comparators of one form that differ only in their key function, which is the last thing the
// test for a copy reads. There is a copy for four of them. The fifth differs from each of the
// four in that last class alone, the sixth in the class read before it, and the seventh in the
// first.
import java.util.*;
import java.util.function.ToLongFunction;

public class ShapeLastStep {
    record Item(int id, long total) {}

    static void sorts(String what, Comparator<Item> order) {
        for (int size : new int[] {2, 5, 17}) {
            Item[] items = new Item[size];
            for (int i = 0; i < size; i++) items[i] = new Item(i, (i * 7) % 5);
            Arrays.sort(items, order);
            StringBuilder b = new StringBuilder(what);
            for (Item i : items) b.append(' ').append(i.id);
            System.out.println(b);
        }
    }

    public static void main(String[] args) {
        ToLongFunction<Item> total = i -> i.total;
        ToLongFunction<Item> negated = i -> -i.total;
        ToLongFunction<Item> halved = i -> i.total / 2;
        ToLongFunction<Item> byId = i -> i.id % 3;
        ToLongFunction<Item> mixed = i -> (i.id * 3 + i.total) % 4;
        sorts("a", Comparator.comparingLong(total).reversed());
        sorts("b", Comparator.comparingLong(negated).reversed());
        sorts("c", Comparator.comparingLong(halved).reversed());
        sorts("d", Comparator.comparingLong(byId).reversed());
        sorts("e", Comparator.comparingLong(mixed).reversed());
        Comparator<Item> own = (x, y) -> Long.compare(total.applyAsLong(y), total.applyAsLong(x));
        sorts("f", own.reversed());
        sorts("g", Comparator.comparingLong(total).thenComparingLong(byId));
    }
}
