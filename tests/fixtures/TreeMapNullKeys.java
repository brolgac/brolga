import java.util.*;
import java.util.function.Supplier;

/** TreeMap and TreeSet methods given null or non-comparable keys, on empty and non-empty maps. */
public class TreeMapNullKeys {
    static void run(String label, Supplier<Object> s) {
        String out;
        try {
            out = String.valueOf(s.get());
        } catch (RuntimeException e) {
            out = e.getClass().getSimpleName();
        }
        System.out.println(label + ": " + out);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void maps(String name, Supplier<TreeMap> make) {
        for (int filled = 0; filled < 2; filled++) {
            String p = name + (filled == 0 ? " empty " : " one ");
            int f = filled;
            Supplier<TreeMap> m = () -> {
                TreeMap t = make.get();
                if (f == 1) t.put("b", 1);
                return t;
            };
            Object[] keys = {null, new Object()};
            for (Object k : keys) {
                String q = p + (k == null ? "null" : "Object");
                run(q + " put", () -> m.get().put(k, 1));
                run(q + " get", () -> m.get().get(k));
                run(q + " containsKey", () -> m.get().containsKey(k));
                run(q + " remove", () -> m.get().remove(k));
                run(q + " putIfAbsent", () -> m.get().putIfAbsent(k, 1));
                run(q + " computeIfAbsent", () -> m.get().computeIfAbsent(k, x -> 1));
                run(q + " computeIfPresent", () -> m.get().computeIfPresent(k, (x, v) -> 2));
                run(q + " compute", () -> m.get().compute(k, (x, v) -> 2));
                run(q + " merge", () -> m.get().merge(k, 1, (a, b) -> 2));
                run(q + " getOrDefault", () -> m.get().getOrDefault(k, 9));
                run(q + " replace", () -> m.get().replace(k, 2));
                run(q + " replace3", () -> m.get().replace(k, 1, 2));
                run(q + " remove2", () -> m.get().remove(k, 1));
                run(q + " ceilingKey", () -> m.get().ceilingKey(k));
                run(q + " floorKey", () -> m.get().floorKey(k));
                run(q + " higherKey", () -> m.get().higherKey(k));
                run(q + " lowerKey", () -> m.get().lowerKey(k));
                run(q + " ceilingEntry", () -> m.get().ceilingEntry(k));
                run(q + " headMap", () -> m.get().headMap(k).size());
                run(q + " headMap incl", () -> m.get().headMap(k, true).size());
                run(q + " tailMap", () -> m.get().tailMap(k).size());
                run(q + " subMap lo", () -> m.get().subMap(k, "z").size());
                run(q + " subMap hi", () -> m.get().subMap("a", k).size());
                run(q + " keySet contains", () -> m.get().keySet().contains(k));
                run(q + " keySet remove", () -> m.get().keySet().remove(k));
                run(q + " navigableKeySet contains", () -> m.get().navigableKeySet().contains(k));
                run(q + " descendingMap get", () -> m.get().descendingMap().get(k));
                run(q + " headMap view get", () -> m.get().headMap("z").get(k));
                run(q + " tailMap view containsKey", () -> m.get().tailMap("a").containsKey(k));
                run(q + " entrySet contains", () -> m.get().entrySet().contains(new AbstractMap.SimpleEntry(k, 1)));
                run(q + " entrySet remove", () -> m.get().entrySet().remove(new AbstractMap.SimpleEntry(k, 1)));
                run(q + " copy constructor", () -> new TreeMap(Collections.singletonMap(k, 1)).size());
                run(q + " putAll", () -> { TreeMap t = m.get(); t.putAll(Collections.singletonMap(k, 1)); return t.size(); });
                run(q + " TreeSet add", () -> { TreeSet s = new TreeSet(m.get().comparator()); if (f == 1) s.add("b"); return s.add(k); });
                run(q + " TreeSet contains", () -> { TreeSet s = new TreeSet(m.get().comparator()); if (f == 1) s.add("b"); return s.contains(k); });
                run(q + " TreeSet remove", () -> { TreeSet s = new TreeSet(m.get().comparator()); if (f == 1) s.add("b"); return s.remove(k); });
            }
        }
    }

    public static void main(String[] args) {
        maps("natural", TreeMap::new);
        Comparator<Object> nullsFirst = Comparator.nullsFirst((a, b) -> String.valueOf(a).compareTo(String.valueOf(b)));
        maps("nullsFirst", () -> new TreeMap<>(nullsFirst));
        maps("hostile", () -> new TreeMap<>((a, b) -> ((String) a).compareTo((String) b)));
    }
}
