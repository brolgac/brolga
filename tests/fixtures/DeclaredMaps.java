import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Loops over maps declared as {@code Map}, in a program with two kinds of them. */
public class DeclaredMaps {
    static final Map<Integer, Integer> CONSTANT = new HashMap<>();
    private final Map<Integer, Integer> field = new HashMap<>();
    private Map<Integer, Integer> replaced = new HashMap<>();
    // Holds both kinds, one after the other.
    private Map<Integer, Integer> either = new HashMap<>();

    static long local(int n) {
        Map<Integer, Integer> map = new HashMap<>();
        for (int i = 0; i < n; i += 2) map.put(i, i * 3);
        long sum = 0;
        for (int i = 0; i < n; i++) sum += value(map.get(i));
        return sum;
    }

    static long constant(int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) sum += value(CONSTANT.get(i));
        return sum;
    }

    long field(int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) sum += value(field.get(i));
        return sum;
    }

    long replaced(int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) sum += value(replaced.get(i));
        return sum;
    }

    long either(int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) sum += value(either.get(i));
        return sum;
    }

    static long parameter(Map<Integer, Integer> map, int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) sum += value(map.get(i));
        return sum;
    }

    static int value(Integer found) {
        return found == null ? 1 : found;
    }

    static void fill(Map<Integer, Integer> map, int step) {
        for (int i = 0; i < 90; i += step) map.put(i, i * step);
    }

    public static void main(String[] args) {
        DeclaredMaps maps = new DeclaredMaps();
        fill(CONSTANT, 3);
        fill(maps.field, 4);
        fill(maps.replaced, 5);
        fill(maps.either, 6);
        System.out.println(local(100) + " " + constant(100) + " " + maps.field(100) + " " + maps.replaced(100) + " " + maps.either(100));
        maps.replaced = new HashMap<>();
        maps.replaced.put(null, 7);
        Map<Integer, Integer> linked = new LinkedHashMap<>(8, 0.75f, true);
        fill(linked, 30);
        maps.either = linked;
        System.out.println(maps.replaced(100) + " " + maps.either(50) + " " + linked);
        System.out.println(parameter(linked, 40) + " " + linked + " " + parameter(CONSTANT, 40));
    }
}
