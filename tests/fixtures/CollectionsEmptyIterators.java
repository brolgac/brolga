import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Spliterator;

/** Exercises the empty traversal methods documented by the Java 25 collections API. */
public class CollectionsEmptyIterators {
    private static void call(String label, Runnable action) {
        try {
            action.run();
            System.out.println(label + "=ok");
        } catch (Throwable failure) {
            System.out.println(label + "=" + failure.getClass().getSimpleName());
        }
    }

    private static void iterator(String label, Iterator<?> it) {
        System.out.println(label + ".hasNext=" + it.hasNext());
        call(label + ".next", it::next);
        call(label + ".remove", it::remove);
        call(label + ".forEachRemaining(null)", () -> it.forEachRemaining(null));
        call(label + ".forEachRemaining(action)", () -> it.forEachRemaining(x -> { }));
    }

    private static void listIterator(String label, ListIterator<Object> it) {
        iterator(label, it);
        System.out.println(label + ".hasPrevious=" + it.hasPrevious());
        call(label + ".previous", it::previous);
        System.out.println(label + ".nextIndex=" + it.nextIndex());
        System.out.println(label + ".previousIndex=" + it.previousIndex());
        call(label + ".set", () -> it.set("x"));
        call(label + ".add", () -> it.add("x"));
    }

    private static void enumeration(String label, Enumeration<?> e) {
        System.out.println(label + ".hasMoreElements=" + e.hasMoreElements());
        call(label + ".nextElement", e::nextElement);
        iterator(label + ".asIterator", e.asIterator());
    }

    private static void spliterator(String label, Spliterator<?> s) {
        System.out.println(label + ".estimateSize=" + s.estimateSize());
        System.out.println(label + ".exactSize=" + s.getExactSizeIfKnown());
        System.out.println(label + ".characteristics=" + s.characteristics());
        System.out.println(label + ".hasSized=" + s.hasCharacteristics(Spliterator.SIZED));
        System.out.println(label + ".hasSorted=" + s.hasCharacteristics(Spliterator.SORTED));
        System.out.println(label + ".trySplit=" + (s.trySplit() == null));
        call(label + ".tryAdvance(null)", () -> s.tryAdvance(null));
        System.out.println(label + ".tryAdvance(action)=" + s.tryAdvance(x -> { }));
        call(label + ".forEachRemaining(null)", () -> s.forEachRemaining(null));
        call(label + ".forEachRemaining(action)", () -> s.forEachRemaining(x -> { }));
        call(label + ".getComparator", s::getComparator);
    }

    private static void collection(String label, Collection<?> c) {
        iterator(label + ".iterator", c.iterator());
        spliterator(label + ".spliterator", c.spliterator());
    }

    private static void map(String label, Map<Object, Object> m) {
        collection(label + ".keySet", m.keySet());
        collection(label + ".values", m.values());
        collection(label + ".entrySet", m.entrySet());
    }

    public static void main(String[] args) {
        iterator("emptyIterator", Collections.emptyIterator());
        listIterator("emptyListIterator", Collections.emptyListIterator());
        enumeration("emptyEnumeration", Collections.emptyEnumeration());
        enumeration("enumeration(emptyList)", Collections.enumeration(Collections.emptyList()));
        List<Object> list = Collections.emptyList();
        collection("emptyList", list);
        listIterator("emptyList.listIterator", list.listIterator());
        listIterator("emptyList.listIterator(0)", list.listIterator(0));
        collection("emptySet", Collections.emptySet());
        map("emptyMap", Collections.emptyMap());
    }
}
