import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Spliterator;

/**
 * Which empty objects of {@code Collections} this library shares. The documentation leaves that
 * open, so the test reads the native output alone.
 */
public class CollectionsEmptyShared {
    private static void same(String label, Object first, Object second) {
        System.out.println(label + " " + (first == second));
    }

    public static void main(String[] args) {
        Enumeration<String> enumeration = Collections.emptyEnumeration();
        same("enumeration", enumeration, Collections.emptyEnumeration());
        same("enumeration.asIterator", enumeration.asIterator(), Collections.emptyIterator());

        List<String> list = Collections.emptyList();
        same("list.iterator", list.iterator(), Collections.emptyIterator());
        same("list.listIterator", list.listIterator(), Collections.emptyListIterator());
        same("list.listIterator(0)", list.listIterator(0), list.listIterator(0));
        same("list.spliterator", list.spliterator(), list.spliterator());

        Spliterator<Object> spliterator = Collections.emptySet().spliterator();
        same("set.iterator", Collections.emptySet().iterator(), Collections.emptyIterator());
        same("set.spliterator", spliterator, Collections.emptySet().spliterator());
        same("map.keySet", Collections.emptyMap().keySet(), Collections.emptySet());
        same("map.values", Collections.emptyMap().values(), Collections.emptySet());
        same("map.entrySet", Collections.emptyMap().entrySet(), Collections.emptySet());
    }
}
