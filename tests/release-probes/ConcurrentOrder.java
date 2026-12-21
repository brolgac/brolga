import java.util.concurrent.ConcurrentHashMap;

// The iteration order of a ConcurrentHashMap.
public class ConcurrentOrder {
    public static void main(String[] args) {
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();
        for (String key : new String[] {"zebra", "apple", "mango", "kiwi", "banana"}) {
            map.put(key, 1);
        }
        System.out.println(map.keySet());
    }
}
