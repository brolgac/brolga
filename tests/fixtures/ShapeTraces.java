// An exception thrown inside a copied sort shows the program's own methods and lines.
import java.util.*;

public class ShapeTraces {
    record Item(int id, long total) {}

    static int id(Item i) {
        if (i.id == 6) throw new IllegalStateException("boom");
        return i.id;
    }

    static void sort(Item[] items) {
        Comparator<Item> order =
                Comparator.comparingLong(Item::total)
                        .reversed()
                        .thenComparingInt(ShapeTraces::id);
        Arrays.sort(items, order);
    }

    public static void main(String[] args) {
        Item[] items = new Item[9];
        for (int i = 0; i < items.length; i++) items[i] = new Item(i, i % 2);
        try {
            sort(items);
        } catch (IllegalStateException e) {
            e.printStackTrace();
        }
        sort(items);
    }
    // ends with an uncaught exception
}
