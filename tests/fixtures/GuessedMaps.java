import java.util.AbstractMap;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/** One call of {@code get} in a loop that receives maps of every kind, and null. */
public class GuessedMaps {
    enum Colour { RED, GREEN, BLUE }

    record Holder(Map<Object, Object> map) {}

    /** Answers in its own way. */
    static class Counting extends HashMap<Object, Object> {
        int asked;

        @Override
        public Object get(Object key) {
            asked++;
            return super.get(key);
        }
    }

    /** A subclass that leaves {@code get} as it is. */
    static class Named extends HashMap<Object, Object> {}

    /** No relation of {@code HashMap}. */
    static class Echo extends AbstractMap<Object, Object> {
        @Override
        public Object get(Object key) {
            return "echo " + key;
        }

        @Override
        public Set<Map.Entry<Object, Object>> entrySet() {
            return Set.of();
        }
    }

    static final class Failing {
        @Override
        public int hashCode() {
            throw new IllegalStateException("no hash");
        }
    }

    static String parameter(Map<Object, Object> map, Object[] keys) {
        StringBuilder out = new StringBuilder();
        for (Object key : keys) out.append(map.get(key)).append(' ');
        return out.toString();
    }

    static String throughAbstractMap(AbstractMap<Object, Object> map, Object[] keys) {
        StringBuilder out = new StringBuilder();
        for (Object key : keys) out.append(map.get(key)).append(' ');
        return out.toString();
    }

    static String throughHashMap(HashMap<Object, Object> map, Object[] keys) {
        StringBuilder out = new StringBuilder();
        for (Object key : keys) out.append(map.get(key)).append(' ');
        return out.toString();
    }

    static String component(Holder holder, Object[] keys) {
        StringBuilder out = new StringBuilder();
        for (Object key : keys) out.append(holder.map().get(key)).append(' ');
        return out.toString();
    }

    /** The kind changes from one round to the next. */
    static String mixed(List<Map<Object, Object>> maps, Object key) {
        StringBuilder out = new StringBuilder();
        for (Map<Object, Object> map : maps) out.append(map.get(key)).append(' ');
        return out.toString();
    }

    static int twoInOneExpression(Map<Object, Object> first, Map<Object, Object> second, int n) {
        int same = 0;
        for (int i = 0; i < n; i++) {
            if (first.get(i) == second.get(i)) same++;
        }
        return same;
    }

    static int value(Object found) {
        return found == null ? 1 : found.hashCode() & 7;
    }

    /** More lookups than the compiler tests the map for. */
    static int twenty(Map<Object, Object> map, int n) {
        int sum = 0;
        for (int i = 0; i < n; i++) {
            sum += value(map.get(i + 0));
            sum += value(map.get(i + 1));
            sum += value(map.get(i + 2));
            sum += value(map.get(i + 3));
            sum += value(map.get(i + 4));
            sum += value(map.get(i + 5));
            sum += value(map.get(i + 6));
            sum += value(map.get(i + 7));
            sum += value(map.get(i + 8));
            sum += value(map.get(i + 9));
            sum += value(map.get(i + 10));
            sum += value(map.get(i + 11));
            sum += value(map.get(i + 12));
            sum += value(map.get(i + 13));
            sum += value(map.get(i + 14));
            sum += value(map.get(i + 15));
            sum += value(map.get(i + 16));
            sum += value(map.get(i + 17));
            sum += value(map.get(i + 18));
            sum += value(map.get(i + 19));
        }
        return sum;
    }

    static int resultUnused(Map<Object, Object> map, int n) {
        int i = 0;
        for (; i < n; i++) map.get(i);
        return i;
    }

    static String caught(Map<Object, Object> map, Object[] keys) {
        StringBuilder out = new StringBuilder();
        for (Object key : keys) {
            try {
                out.append(map.get(key)).append(' ');
            } catch (RuntimeException e) {
                out.append(e.getClass().getSimpleName()).append(' ');
            }
        }
        return out.toString();
    }

    static Map<Object, Object> fill(Map<Object, Object> map) {
        map.put(1, "one");
        map.put(2, "two");
        map.put("three", 3);
        return map;
    }

    static void failure(String name, Runnable run) {
        try {
            run.run();
            System.out.println(name + " returned");
        } catch (RuntimeException e) {
            StackTraceElement top = e.getStackTrace()[0];
            StackTraceElement own = null;
            for (StackTraceElement frame : e.getStackTrace()) {
                if (own == null && frame.getMethodName().equals("parameter")) own = frame;
            }
            System.out.println(name + " " + e.getClass().getName() + " " + (own == null ? "" : "line " + own.getLineNumber())
                    + (e instanceof IllegalStateException ? " in " + top.getMethodName() : ""));
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void main(String[] args) {
        Object[] keys = {1, 2, "three", 4, 1L, 'c', 2.0};
        Object[] withNull = {1, null, 2};
        Counting counting = new Counting();
        LinkedHashMap<Object, Object> byAccess = new LinkedHashMap<>(16, 0.75f, true);
        List<Map<Object, Object>> maps = List.of(
                fill(new HashMap<>()), fill(new LinkedHashMap<>()), fill(byAccess), fill(counting), fill(new Named()),
                fill(new ConcurrentHashMap<>()), new Echo(), Map.of(1, "of"), Collections.unmodifiableMap(fill(new HashMap<>())));
        for (int name = 0; name < maps.size(); name++) {
            Map<Object, Object> map = maps.get(name);
            System.out.println(name + " " + parameter(map, keys) + component(new Holder(map), keys));
            System.out.println(name + " " + caught(map, withNull) + resultUnused(map, 5));
            // The documentation names no class for the last two.
            if (name < 7) System.out.println(throughAbstractMap((AbstractMap) map, keys));
            if (map instanceof HashMap) System.out.println(throughHashMap((HashMap) map, keys));
        }
        System.out.println(mixed(maps, 1) + mixed(maps, 9));
        System.out.println(component(new Holder(maps.get(4)), withNull) + caught(maps.get(4), keys));
        System.out.println("asked " + counting.asked + " order " + byAccess.keySet());
        System.out.println(twoInOneExpression(maps.get(0), maps.get(1), 6) + " " + twoInOneExpression(maps.get(4), maps.get(6), 6));

        System.out.println(twenty(maps.get(0), 9) + " " + twenty(maps.get(1), 9) + " " + twenty(maps.get(6), 9));

        Map<Object, Object> sorted = new TreeMap<>(Map.of(1, "a", 2, "b"));
        System.out.println(parameter(sorted, new Object[] {1, 2, 3}));
        Map<Object, Object> colours = new EnumMap(Map.of(Colour.RED, 1));
        System.out.println(parameter(colours, new Object[] {Colour.RED, Colour.BLUE, "RED"}));
        Map<Object, Object> identity = new IdentityHashMap<>();
        identity.put("k", 1);
        System.out.println(parameter(identity, new Object[] {"k", new String("k")}));

        failure("null map", () -> parameter(null, keys));
        failure("null map, no keys", () -> parameter(null, new Object[0]));
        failure("failing key", () -> parameter(maps.get(0), new Object[] {1, new Failing()}));
        failure("failing key, other map", () -> parameter(maps.get(1), new Object[] {1, new Failing()}));
        failure("null key", () -> parameter(new TreeMap<>(Map.of(1, 1)), withNull));
        failure("wrong key", () -> parameter(sorted, new Object[] {"text"}));
    }
}
