import java.util.ArrayList;
import java.util.Collection;
import java.util.ConcurrentModificationException;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Which operations on a map or collection make an iterator made earlier fail on its next step.
 * Replacing the value of a present key or adding a present element changes no structure, so those
 * leave the iterator alone, in every map kind and view; adding or removing a mapping stops it.
 * Collections whose own detection is a matter of timing, or of implementation detail the
 * documentation leaves open, are not listed.
 */
public class IteratorFailFast {
    static final String[] KEYS = {"a", "b", "c", "d"};
    static final String[] MAP_OPS = {"put-existing", "put-existing-same", "setValue", "replace", "replace3", "compute-existing",
        "computeIfPresent", "merge-existing", "replaceAll", "putIfAbsent-existing", "computeIfAbsent-existing", "get",
        "containsKey", "remove-absent", "put-new", "remove"};
    static final String[] COLLECTION_OPS = {"add-existing", "set", "sort", "replaceAll", "contains", "remove-absent", "addAll-empty",
        "retainAll-all", "add-new", "remove", "reverse"};

    static Map<String, String> makeMap(String kind) {
        return switch (kind) {
            case "HashMap" -> new HashMap<>();
            case "LinkedHashMap" -> new LinkedHashMap<>();
            case "LinkedHashMap-access" -> new LinkedHashMap<>(16, 0.75f, true);
            case "TreeMap" -> new TreeMap<>();
            case "TreeMap-descending" -> new TreeMap<String, String>().descendingMap();
            case "TreeMap-head" -> new TreeMap<String, String>().headMap("zzz", true);
            case "Hashtable" -> new Hashtable<>();
            default -> new IdentityHashMap<>();
        };
    }

    static String afterNext(Iterator<?> it) {
        int steps = 0;
        try {
            while (it.hasNext()) {
                it.next();
                steps++;
            }
            return "ok" + steps;
        } catch (ConcurrentModificationException e) {
            return "CME";
        }
    }

    @SuppressWarnings("unchecked")
    static void maps() {
        for (String kind : new String[] {"HashMap", "LinkedHashMap", "LinkedHashMap-access", "TreeMap", "TreeMap-descending",
            "TreeMap-head", "Hashtable", "IdentityHashMap"}) {
            for (String view : new String[] {"keys", "values", "entries"}) {
                StringBuilder row = new StringBuilder(kind + " " + view + ":");
                for (String op : MAP_OPS) {
                    Map<String, String> m = makeMap(kind);
                    for (String k : KEYS) {
                        m.put(k, k.toUpperCase());
                    }
                    Iterator<?> it = view.equals("keys") ? m.keySet().iterator()
                            : view.equals("values") ? m.values().iterator() : m.entrySet().iterator();
                    Object first = it.next();
                    switch (op) {
                        case "put-existing" -> m.put("b", "X");
                        case "put-existing-same" -> m.put("b", m.get("b"));
                        case "setValue" -> {
                            if (first instanceof Map.Entry<?, ?> e) {
                                ((Map.Entry<String, String>) e).setValue("S");
                            }
                        }
                        case "replace" -> m.replace("b", "R");
                        case "replace3" -> m.replace("b", "B", "R3");
                        case "compute-existing" -> m.compute("b", (k, v) -> v + "c");
                        case "computeIfPresent" -> m.computeIfPresent("b", (k, v) -> v + "p");
                        case "merge-existing" -> m.merge("b", "m", (x, y) -> x + y);
                        case "replaceAll" -> m.replaceAll((k, v) -> v + "r");
                        case "putIfAbsent-existing" -> m.putIfAbsent("b", "n");
                        case "computeIfAbsent-existing" -> m.computeIfAbsent("b", k -> "n");
                        case "get" -> m.get("b");
                        case "containsKey" -> m.containsKey("b");
                        case "remove-absent" -> m.remove("zz");
                        case "put-new" -> m.put("z", "Z");
                        default -> m.remove("d");
                    }
                    row.append(' ').append(op).append('=').append(afterNext(it));
                }
                System.out.println(row);
            }
        }
    }

    static void collections() {
        String[] names = {"ArrayList", "LinkedList", "TreeSet", "HashSet", "LinkedHashSet", "PriorityQueue"};
        for (String name : names) {
            StringBuilder row = new StringBuilder(name + ":");
            for (String op : COLLECTION_OPS) {
                Collection<String> c = switch (name) {
                    case "ArrayList" -> new ArrayList<>();
                    case "LinkedList" -> new LinkedList<>();
                    case "TreeSet" -> new TreeSet<>();
                    case "HashSet" -> new HashSet<>();
                    case "LinkedHashSet" -> new LinkedHashSet<>();
                    default -> new PriorityQueue<>();
                };
                c.addAll(List.of("a", "b", "c", "d"));
                Iterator<String> it = c.iterator();
                it.next();
                switch (op) {
                    case "add-existing" -> c.add("b");
                    case "set" -> {
                        if (c instanceof List<String> l) {
                            l.set(1, "X");
                        }
                    }
                    case "sort" -> {
                        if (c instanceof List<String> l) {
                            l.sort(null);
                        }
                    }
                    case "replaceAll" -> {
                        if (c instanceof List<String> l) {
                            l.replaceAll(s -> s + "r");
                        }
                    }
                    case "contains" -> c.contains("b");
                    case "remove-absent" -> c.remove("zz");
                    case "addAll-empty" -> c.addAll(List.of());
                    case "retainAll-all" -> c.retainAll(List.of("a", "b", "c", "d"));
                    case "add-new" -> c.add("z");
                    case "remove" -> c.remove("d");
                    default -> {
                        if (c instanceof List<String> l) {
                            Collections.reverse(l);
                        }
                    }
                }
                row.append(' ').append(op).append('=').append(afterNext(it));
            }
            System.out.println(row);
        }
    }

    public static void main(String[] args) {
        maps();
        collections();
    }
}
