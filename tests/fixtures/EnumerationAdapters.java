import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.Iterator;
import java.util.List;
import java.util.ListResourceBundle;
import java.util.Properties;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;
import java.util.StringTokenizer;
import java.util.Vector;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Exercises enumerations returned by the Java 25 collections and resource APIs. */
public class EnumerationAdapters {
    private static void call(String label, Runnable action) {
        try {
            action.run();
            System.out.println(label + "=ok");
        } catch (Throwable failure) {
            System.out.println(label + "=" + failure.getClass().getName());
        }
    }

    private static String sorted(List<String> values) {
        Collections.sort(values);
        return values.toString();
    }

    private static void probe(String label, Supplier<Enumeration<?>> source) {
        Enumeration<?> e = source.get();
        System.out.println(label + ".hasMoreElements=" + e.hasMoreElements());
        List<String> values = new ArrayList<>();
        while (e.hasMoreElements()) {
            values.add(String.valueOf(e.nextElement()));
        }
        System.out.println(label + ".elements=" + sorted(values));
        call(label + ".nextElementPastEnd", e::nextElement);

        Iterator<?> it = source.get().asIterator();
        System.out.println(label + ".asIterator.hasNext=" + it.hasNext());
        values = new ArrayList<>();
        while (it.hasNext()) {
            values.add(String.valueOf(it.next()));
        }
        System.out.println(label + ".asIterator.elements=" + sorted(values));
        call(label + ".asIterator.nextPastEnd", it::next);
        call(label + ".asIterator.removeBeforeNext", () -> source.get().asIterator().remove());

        it = source.get().asIterator();
        try {
            it.next();
        } catch (java.util.NoSuchElementException expected) {
            // An empty adapter has no successful next call.
        }
        Iterator<?> afterNext = it;
        call(label + ".asIterator.removeAfterNextAttempt", afterNext::remove);

        it = source.get().asIterator();
        List<String> remaining = new ArrayList<>();
        it.forEachRemaining(value -> remaining.add(String.valueOf(value)));
        System.out.println(label + ".asIterator.forEachRemaining=" + sorted(remaining));
        Iterator<?> withNull = source.get().asIterator();
        call(label + ".asIterator.forEachRemaining(null)", () -> withNull.forEachRemaining(null));
    }

    private static Hashtable<String, String> table(boolean filled) {
        Hashtable<String, String> table = new Hashtable<>();
        if (filled) {
            table.put("a", "A");
        }
        return table;
    }

    private static Vector<String> vector(boolean filled) {
        Vector<String> vector = new Vector<>();
        if (filled) {
            vector.add("a");
        }
        return vector;
    }

    private static Properties properties(boolean filled) {
        Properties properties = new Properties();
        if (filled) {
            properties.put("a", "A");
        }
        return properties;
    }

    private static ConcurrentHashMap<String, String> concurrentMap(boolean filled) {
        ConcurrentHashMap<String, String> map = new ConcurrentHashMap<>();
        if (filled) {
            map.put("a", "A");
        }
        return map;
    }

    private static final class ListBundle extends ListResourceBundle {
        private final boolean filled;

        ListBundle(boolean filled) {
            this.filled = filled;
        }

        ListBundle withParent(ResourceBundle parent) {
            setParent(parent);
            return this;
        }

        @Override
        protected Object[][] getContents() {
            return filled ? new Object[][] {{"a", "A"}} : new Object[0][0];
        }
    }

    private static final class PropertyBundle extends PropertyResourceBundle {
        PropertyBundle(boolean filled) throws IOException {
            super(new StringReader(filled ? "a=A\n" : ""));
        }

        PropertyBundle withParent(ResourceBundle parent) {
            setParent(parent);
            return this;
        }
    }

    private static PropertyBundle propertyBundle(boolean filled) {
        try {
            return new PropertyBundle(filled);
        } catch (IOException failure) {
            throw new AssertionError(failure);
        }
    }

    public static void main(String[] args) {
        probe("Collections.emptyEnumeration", Collections::emptyEnumeration);
        probe("Collections.enumeration.empty", () -> Collections.enumeration(Collections.emptyList()));
        probe("Collections.enumeration.one", () -> Collections.enumeration(Collections.singletonList("a")));
        probe("Hashtable.keys.empty", () -> table(false).keys());
        probe("Hashtable.keys.one", () -> table(true).keys());
        probe("Hashtable.elements.empty", () -> table(false).elements());
        probe("Hashtable.elements.one", () -> table(true).elements());
        probe("Vector.elements.empty", () -> vector(false).elements());
        probe("Vector.elements.one", () -> vector(true).elements());
        probe("StringTokenizer.empty", () -> new StringTokenizer(""));
        probe("StringTokenizer.one", () -> new StringTokenizer("a"));
        probe("Properties.keys.empty", () -> properties(false).keys());
        probe("Properties.keys.one", () -> properties(true).keys());
        probe("Properties.elements.empty", () -> properties(false).elements());
        probe("Properties.elements.one", () -> properties(true).elements());
        probe("Properties.propertyNames.empty", () -> properties(false).propertyNames());
        probe("Properties.propertyNames.one", () -> properties(true).propertyNames());
        probe("ListResourceBundle.getKeys.empty", () -> new ListBundle(false).getKeys());
        probe("ListResourceBundle.getKeys.one", () -> new ListBundle(true).getKeys());
        probe("ListResourceBundle.getKeys.parent", () -> new ListBundle(true)
                .withParent(new ListBundle(true)).getKeys());
        probe("PropertyResourceBundle.getKeys.empty", () -> propertyBundle(false).getKeys());
        probe("PropertyResourceBundle.getKeys.one", () -> propertyBundle(true).getKeys());
        probe("PropertyResourceBundle.getKeys.parent", () -> propertyBundle(true)
                .withParent(propertyBundle(true)).getKeys());
        probe("ConcurrentHashMap.keys.empty", () -> concurrentMap(false).keys());
        probe("ConcurrentHashMap.keys.one", () -> concurrentMap(true).keys());
        probe("ConcurrentHashMap.elements.empty", () -> concurrentMap(false).elements());
        probe("ConcurrentHashMap.elements.one", () -> concurrentMap(true).elements());
    }
}
