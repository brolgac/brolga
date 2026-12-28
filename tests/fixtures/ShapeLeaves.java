// Comparators of one form that differ only in a key function, so that the tests for their
// copies share all but their last steps. There is a copy for four of them; the fifth and the
// sixth match none.
import java.util.*;

public class ShapeLeaves {
    record Item(int id, long total) {}

    static void sorts(String what, Comparator<Item> order) {
        for (int size : new int[] {2, 5, 17}) {
            Item[] items = new Item[size];
            for (int i = 0; i < size; i++) items[i] = new Item(i, (i * 7) % 3);
            Arrays.sort(items, order);
            StringBuilder b = new StringBuilder(what);
            for (Item i : items) b.append(' ').append(i.id);
            System.out.println(b);
        }
    }

    public static void main(String[] args) {
        sorts("a", Comparator.comparingLong(Item::total).reversed().thenComparingInt(i -> i.id));
        sorts("b", Comparator.comparingLong(Item::total).reversed().thenComparingInt(i -> -i.id));
        sorts("c", Comparator.comparingLong(Item::total).reversed().thenComparingInt(i -> i.id % 4));
        sorts("d", Comparator.comparingLong(Item::total).reversed().thenComparingInt(i -> -i.id % 4));
        sorts("e", Comparator.comparingLong(Item::total).reversed().thenComparingInt(i -> 9 - i.id));
        sorts("f", Comparator.comparingLong((Item i) -> -i.total).reversed().thenComparingInt(i -> i.id));
    }
}
