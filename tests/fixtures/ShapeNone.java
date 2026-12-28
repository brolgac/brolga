// Sorts for which there is no copy to make: the comparators hold no other comparator or key
// function that cannot change.
import java.util.*;

public class ShapeNone {
    record Item(int id, long total) {}

    static final class ByField implements Comparator<Item> {
        Comparator<Item> inner;
        public int compare(Item a, Item b) { return inner.compare(a, b); }
    }

    static void show(String what, Item[] items) {
        StringBuilder b = new StringBuilder(what);
        for (Item i : items) b.append(' ').append(i.id);
        System.out.println(b);
    }

    public static void main(String[] args) {
        Item[] items = new Item[20];
        for (int i = 0; i < items.length; i++) items[i] = new Item(i, (i * 7) % 5);
        ByField field = new ByField();
        field.inner = (a, b) -> Long.compare(a.total, b.total);
        Arrays.sort(items, field);
        show("field", items);
        field.inner = (a, b) -> b.id - a.id;
        Arrays.sort(items, field);
        show("replaced", items);
        Arrays.sort(items, (a, b) -> Long.compare(b.total, a.total));
        show("plain", items);
    }
}
