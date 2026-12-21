import java.util.*;

/** keySet().remove reports whether the key was present, even when it maps to null. */
public class MapKeySetRemove {
    /** A map defined only by its entry set, as AbstractMap's documentation describes. */
    static final class ListMap extends AbstractMap<String, String> {
        private final List<Map.Entry<String, String>> entries = new ArrayList<>();

        @Override
        public Set<Map.Entry<String, String>> entrySet() {
            return new AbstractSet<>() {
                @Override
                public Iterator<Map.Entry<String, String>> iterator() {
                    return entries.iterator();
                }

                @Override
                public int size() {
                    return entries.size();
                }
            };
        }

        @Override
        public String put(String key, String value) {
            for (Map.Entry<String, String> e : entries) {
                if (Objects.equals(e.getKey(), key)) {
                    return e.setValue(value);
                }
            }
            entries.add(new AbstractMap.SimpleEntry<>(key, value));
            return null;
        }
    }

    public static void main(String[] args) {
        List<Map<String, String>> maps = List.of(new HashMap<>(), new LinkedHashMap<>(), new TreeMap<>(),
            new IdentityHashMap<>(), new LinkedHashMap<>(4, 0.75f, true), new ListMap());
        for (Map<String, String> m : maps) {
            String name = m instanceof ListMap ? "AbstractMap subclass" : m.getClass().getSimpleName();
            m.put("apples", "no");
            m.put("bananas", "yes");
            m.put("cherries", null);
            Set<String> keys = m.keySet();
            System.out.println(name + ": present " + keys.remove("bananas") + ", again " + keys.remove("bananas")
                + ", null value " + keys.remove("cherries") + ", null value again " + keys.remove("cherries")
                + ", absent " + keys.remove("dates") + ", left " + m.size() + " " + m.containsKey("cherries"));
        }

        TreeMap<String, String> t = new TreeMap<>();
        t.put("a", null);
        t.put("b", null);
        t.put("c", null);
        t.put("d", "x");
        System.out.println("navigableKeySet: " + t.navigableKeySet().remove("a") + " " + t);
        System.out.println("descendingKeySet: " + t.descendingKeySet().remove("b") + " " + t);
        System.out.println("headMap keySet in range: " + t.headMap("d").keySet().remove("c") + " " + t);
        System.out.println("headMap keySet out of range: " + t.headMap("d").keySet().remove("d") + " " + t);
    }
}
