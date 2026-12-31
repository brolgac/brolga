import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** The same loop asks maps of several classes, two of which have a lookup of their own. */
public class MapLookupsOverridden {
    static final class Defaults extends HashMap<Integer, Integer> {
        private static final long serialVersionUID = 1;
        @Override public Integer get(Object key) { return Objects.requireNonNullElse(super.get(key), -1); }
    }

    static long sum(HashMap<Integer, Integer> map, int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) {
            Integer found = map.get(i);
            sum += found == null ? 1000 : found;
        }
        return sum;
    }

    public static void main(String[] args) {
        HashMap<Integer, Integer> plain = new HashMap<>();
        Defaults defaults = new Defaults();
        // Its lookup moves the entry to the end.
        LinkedHashMap<Integer, Integer> recent = new LinkedHashMap<>(16, 0.75f, true);
        for (int i = 9; i >= 0; i--) {
            plain.put(i * 2, i);
            defaults.put(i * 2, i);
            recent.put(i * 2, i);
        }
        System.out.println(recent);
        for (Map<Integer, Integer> map : java.util.List.of(plain, defaults, recent)) System.out.println(sum((HashMap<Integer, Integer>) map, 12));
        System.out.println(recent);
    }
}
