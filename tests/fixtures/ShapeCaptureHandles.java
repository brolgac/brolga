// A comparator with a copy holds its callbacks for good: neither a handle nor an updater that
// this program can find writes one. The JVM names the fields of a lambda's class `arg$1` and
// up, and refuses the write. Whatever a lookup answers, no callback changes.
import java.lang.invoke.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReferenceFieldUpdater;
import java.util.function.*;

public class ShapeCaptureHandles {
    record Item(int id, long total) {}

    static String sorted(Comparator<Item> order) {
        Item[] items = new Item[9];
        for (int i = 0; i < items.length; i++) items[i] = new Item(i, (i * 7) % 3);
        Arrays.sort(items, order);
        StringBuilder b = new StringBuilder();
        for (Item i : items) b.append(' ').append(i.id);
        return b.toString();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void main(String[] args) {
        ToLongFunction<Item> total = i -> i.total;
        ToLongFunction<Item> negated = i -> -i.total;
        ToIntFunction<Item> id = i -> i.id;
        Comparator<Item> own = (a, b) -> Long.compare(total.applyAsLong(a), total.applyAsLong(b));
        Comparator<Item> mine = own.thenComparingInt(id);
        Comparator<Item> library = Comparator.comparingLong(total).reversed();
        System.out.println("before" + sorted(mine) + " and" + sorted(library));
        int written = 0;
        for (Object target : new Object[] {own, mine, library}) {
            Class holder = target.getClass();
            for (String name : new String[] {"arg$1", "arg$2", "cap$0", "cap$1"}) {
                for (Class type : new Class[] {ToLongFunction.class, ToIntFunction.class, Comparator.class, Object.class}) {
                    Object other = type == ToLongFunction.class ? negated : null;
                    try {
                        MethodHandles.lookup().findVarHandle(holder, name, type).set(target, other);
                        written++;
                    } catch (Throwable refused) {
                        // The lookup or the write is refused.
                    }
                    try {
                        AtomicReferenceFieldUpdater.newUpdater(holder, type, name).set(target, other);
                        written++;
                    } catch (Throwable refused) {
                        // The field is not volatile, or is not found.
                    }
                }
            }
        }
        System.out.println("written " + written);
        System.out.println("after" + sorted(mine) + " and" + sorted(library));
    }
}
