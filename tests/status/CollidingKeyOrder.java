import java.util.HashMap;
import java.util.Map;

/** The order in which a HashMap hands out many keys that share one hash code. */
public class CollidingKeyOrder {
    record Key(int id) implements Comparable<Key> {
        @Override
        public int hashCode() {
            return 7;
        }

        @Override
        public int compareTo(Key other) {
            return Integer.compare(id, other.id);
        }

        @Override
        public String toString() {
            return "k" + id;
        }
    }

    public static void main(String[] args) {
        Map<Key, Integer> map = new HashMap<>(128);
        for (int i = 0; i < 20; i++) {
            map.put(new Key(i * 7 % 20), i);
        }
        System.out.println(map.keySet());
    }
}
