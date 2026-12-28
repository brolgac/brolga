import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.stream.*;

/** What a comparator from nullsFirst or nullsLast does with everything that adds to it or turns it. */
public class NullsThen {
    static final StringBuilder asked = new StringBuilder();

    static String key(String s) {
        asked.append("k(").append(s).append(')');
        return s == null ? "" : s;
    }

    static int length(String s) {
        asked.append("n(").append(s).append(')');
        return s == null ? -1 : s.length();
    }

    static final Comparator<String> BY = (a, b) -> {
        asked.append("c(").append(a).append(',').append(b).append(')');
        return String.valueOf(a).compareTo(String.valueOf(b));
    };
    static final Comparator<String> FAILS = (a, b) -> {
        throw new IllegalStateException(a + "," + b);
    };

    static final Map<String, UnaryOperator<Comparator<String>>> STEPS = new LinkedHashMap<>();
    static {
        STEPS.put("reversed", c -> c.reversed());
        STEPS.put("reverseOrder", c -> Collections.reverseOrder(c));
        STEPS.put("then", c -> c.thenComparing(BY));
        STEPS.put("thenKey", c -> c.thenComparing(NullsThen::key));
        STEPS.put("thenKeyBy", c -> c.thenComparing(NullsThen::key, BY));
        STEPS.put("thenInt", c -> c.thenComparingInt(NullsThen::length));
        STEPS.put("thenLong", c -> c.thenComparingLong(NullsThen::length));
        STEPS.put("thenDouble", c -> c.thenComparingDouble(NullsThen::length));
        STEPS.put("thenFails", c -> c.thenComparing(FAILS));
        STEPS.put("thenNulls", c -> c.thenComparing(Comparator.nullsLast(BY)));
        STEPS.put("thenNever", c -> c.thenComparing((a, b) -> 7));
    }

    static String run(Supplier<Object> call) {
        asked.setLength(0);
        try {
            return call.get() + " " + asked;
        } catch (NullPointerException e) {
            return "NullPointerException " + asked;
        } catch (IllegalStateException e) {
            return "IllegalStateException(" + e.getMessage() + ") " + asked;
        }
    }

    static void table(String what, Comparator<String> c) {
        var line = new StringBuilder(what);
        String[] values = {null, "x", "yy"};
        for (String a : values) {
            for (String b : values) {
                line.append(" | ").append(a).append(' ').append(b).append(": ").append(run(() -> c.compare(a, b)));
            }
        }
        System.out.println(line);
    }

    static void chains() {
        Map<String, Comparator<String>> bases = new LinkedHashMap<>();
        bases.put("first", Comparator.nullsFirst(BY));
        bases.put("last", Comparator.nullsLast(BY));
        bases.put("firstNull", Comparator.nullsFirst(null));
        bases.put("lastNull", Comparator.nullsLast(null));
        bases.put("firstLast", Comparator.nullsFirst(Comparator.nullsLast(BY)));
        bases.put("lastFirstNull", Comparator.nullsLast(Comparator.nullsFirst(null)));
        bases.put("byKey", Comparator.comparing((String s) -> s == null ? "" : "z", Comparator.nullsFirst(BY)));
        bases.put("plain", BY);
        bases.put("plainThenNulls", ((Comparator<String>) (a, b) -> 0).thenComparing(Comparator.nullsFirst(BY)));
        bases.forEach((name, base) -> {
            table(name, base);
            STEPS.forEach((one, first) -> {
                Comparator<String> once = first.apply(base);
                table(name + " " + one, once);
                STEPS.forEach((two, second) -> table(name + " " + one + " " + two, second.apply(once)));
            });
            var long_ = base.thenComparingInt(NullsThen::length).reversed().thenComparing(BY).reversed()
                    .thenComparing(NullsThen::key).thenComparingLong(NullsThen::length);
            table(name + " long", long_);
        });
    }

    static void refused(String what, Comparator<String> c) {
        Map<String, Supplier<Object>> calls = new LinkedHashMap<>();
        calls.put("then", () -> c.thenComparing((Comparator<String>) null));
        calls.put("thenKey", () -> c.thenComparing((Function<String, String>) null));
        calls.put("thenNullBy", () -> c.thenComparing((Function<String, String>) null, BY));
        calls.put("thenKeyByNull", () -> c.thenComparing(NullsThen::key, (Comparator<String>) null));
        calls.put("thenNullByNull", () -> c.thenComparing((Function<String, String>) null, (Comparator<String>) null));
        calls.put("thenInt", () -> c.thenComparingInt(null));
        calls.put("thenLong", () -> c.thenComparingLong(null));
        calls.put("thenDouble", () -> c.thenComparingDouble(null));
        calls.forEach((name, call) -> System.out.println(what + " " + name + " of null: "
                + run(() -> call.get() == null ? "null" : "made")));
    }

    static void sorts(String what, Comparator<String> c) {
        String[] words = {"bb", null, "a", null, "ccc", "a", null, "dd"};
        System.out.println(what + " Arrays.sort: " + run(() -> {
            String[] copy = words.clone();
            Arrays.sort(copy, c);
            asked.setLength(0);
            return Arrays.toString(copy);
        }));
        System.out.println(what + " List.sort: " + run(() -> {
            var list = new ArrayList<>(Arrays.asList(words));
            list.sort(c);
            asked.setLength(0);
            return list;
        }));
        System.out.println(what + " sorted: " + run(() -> {
            var list = Arrays.stream(words).sorted(c).collect(Collectors.toList());
            asked.setLength(0);
            return list;
        }));
        System.out.println(what + " TreeMap: " + run(() -> {
            var map = new TreeMap<String, Integer>(c);
            for (int i = 0; i < words.length; i++) map.merge(words[i], 1, Integer::sum);
            var found = map + " " + map.get(null) + " " + map.containsKey(null) + " " + map.remove(null) + " " + map;
            asked.setLength(0);
            return found;
        }));
        System.out.println(what + " TreeMap of one null: " + run(() -> {
            var map = new TreeMap<String, Integer>(c);
            map.put(null, 1);
            map.put(null, 2);
            return map;
        }));
        System.out.println(what + " max, min: " + run(() -> {
            String found = Collections.max(Arrays.asList(words), c) + " " + Collections.min(Arrays.asList(words), c);
            asked.setLength(0);
            return found;
        }));
        System.out.println(what + " minBy, maxBy of nulls: " + run(() ->
                BinaryOperator.minBy(c).apply(null, null) + " " + BinaryOperator.maxBy(c).apply(null, null)));
    }

    static boolean asksAboutNulls(Comparator<String> c) {
        asked.setLength(0);
        c.thenComparing(BY).compare(null, null);
        return asked.toString().contains("c(null,null)");
    }

    @SuppressWarnings("unchecked")
    static void view(String what, Comparator<? super String> found) {
        var c = (Comparator<String>) found;
        System.out.println(what + ": " + asksAboutNulls(c) + " " + asksAboutNulls(c.reversed()) + " "
                + asksAboutNulls(Collections.reverseOrder(c)));
    }

    static void maps(NavigableMap<String, Integer> map) {
        String kind = map.getClass().getSimpleName();
        view(kind, map.comparator());
        view(kind + " descendingMap", map.descendingMap().comparator());
        view(kind + " descendingMap twice", map.descendingMap().descendingMap().comparator());
        view(kind + " reversed", map.reversed().comparator());
        view(kind + " descendingKeySet", map.descendingKeySet().comparator());
        view(kind + " navigableKeySet", map.navigableKeySet().comparator());
        view(kind + " headMap", map.headMap("z").comparator());
        view(kind + " descending headMap", map.descendingMap().headMap("a", true).comparator());
        view(kind + " descending keys", map.descendingMap().navigableKeySet().comparator());
        view(kind + " descending descendingKeySet", map.descendingMap().descendingKeySet().comparator());
    }

    static void sets(NavigableSet<String> set) {
        String kind = set.getClass().getSimpleName();
        view(kind + " descendingSet", set.descendingSet().comparator());
        view(kind + " reversed", set.reversed().comparator());
        view(kind + " descendingSet twice", set.descendingSet().descendingSet().comparator());
        view(kind + " descending headSet", set.descendingSet().headSet("a").comparator());
    }

    static class OwnSet extends AbstractSet<String> implements SortedSet<String> {
        final TreeSet<String> set;
        OwnSet(Comparator<String> c) { set = new TreeSet<>(c); }
        public Iterator<String> iterator() { return set.iterator(); }
        public int size() { return set.size(); }
        public Comparator<? super String> comparator() { return set.comparator(); }
        public SortedSet<String> subSet(String a, String b) { return set.subSet(a, b); }
        public SortedSet<String> headSet(String b) { return set.headSet(b); }
        public SortedSet<String> tailSet(String a) { return set.tailSet(a); }
        public String first() { return set.first(); }
        public String last() { return set.last(); }
    }

    static class OwnMap extends AbstractMap<String, Integer> implements SortedMap<String, Integer> {
        final TreeMap<String, Integer> map;
        OwnMap(Comparator<String> c) { map = new TreeMap<>(c); }
        public Set<Map.Entry<String, Integer>> entrySet() { return map.entrySet(); }
        public Comparator<? super String> comparator() { return map.comparator(); }
        public SortedMap<String, Integer> subMap(String a, String b) { return map.subMap(a, b); }
        public SortedMap<String, Integer> headMap(String b) { return map.headMap(b); }
        public SortedMap<String, Integer> tailMap(String a) { return map.tailMap(a); }
        public String firstKey() { return map.firstKey(); }
        public String lastKey() { return map.lastKey(); }
    }

    static void views() {
        Comparator<String> n = Comparator.nullsFirst(Comparator.naturalOrder());
        for (var c : List.of(n, n.thenComparing(BY), n.reversed())) {
            maps(new TreeMap<>(c));
            maps(new ConcurrentSkipListMap<>(c));
            sets(new TreeSet<>(c));
            sets(new ConcurrentSkipListSet<>(c));
            var set = new OwnSet(c);
            view("own set reversed", set.reversed().comparator());
            view("own set reversed headSet", set.reversed().headSet("a").comparator());
            var map = new OwnMap(c);
            view("own map reversed", map.reversed().comparator());
            view("own map reversed headMap", map.reversed().headMap("a").comparator());
        }
    }

    /** reversed and reverseOrder in every order, with an addition among them. */
    static void turns(String path, Comparator<String> c, int depth) {
        System.out.println(path + " " + asksAboutNulls(c) + " " + c.compare(null, "x") + " " + c.compare("x", "yy"));
        if (depth > 0) {
            turns(path + "R", c.reversed(), depth - 1);
            turns(path + "O", Collections.reverseOrder(c), depth - 1);
            turns(path + "T", c.thenComparingInt(s -> 0), depth - 1);
        }
    }

    public static void main(String[] args) {
        turns("first ", Comparator.nullsFirst(BY), 4);
        turns("last ", Comparator.nullsLast(null), 4);
        views();
        chains();
        Comparator<String> first = Comparator.nullsFirst(BY);
        refused("first", first);
        refused("lastNull", Comparator.nullsLast(null));
        refused("reversed", first.reversed());
        refused("added", first.thenComparing(BY));
        refused("turned", Collections.reverseOrder(first));
        sorts("first", first.thenComparingInt(NullsThen::length));
        sorts("last", Comparator.nullsLast(Comparator.<String>naturalOrder()).thenComparingInt(String::length));
        sorts("lastReversed", Comparator.nullsLast(BY).thenComparing(NullsThen::key).reversed());
        sorts("firstNullThen", Comparator.<String>nullsFirst(null).thenComparingInt(NullsThen::length).thenComparing(BY));
        sorts("firstFails", Comparator.nullsFirst(Comparator.<String>naturalOrder()).thenComparing(FAILS));
    }
}
