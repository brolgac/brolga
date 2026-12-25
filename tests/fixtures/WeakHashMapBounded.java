import java.util.Map;
import java.util.WeakHashMap;

/**
 * Puts many entries under keys it drops, far more than fit the heap maximum the test sets, so it
 * ends only if dead keys leave the map with their values.
 */
public class WeakHashMapBounded {
    static void put(Map<Object, int[]> map, int number) {
        map.put(new Object(), new int[] {number, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
    }

    public static void main(String[] args) {
        WeakHashMap<Object, int[]> map = new WeakHashMap<>();
        for (int i = 0; i < 1_000_000; i++) {
            put(map, i);
        }
        System.out.println("done " + (map.size() < 500_000));
    }
}
