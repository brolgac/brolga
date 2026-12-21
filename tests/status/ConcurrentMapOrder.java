import java.util.concurrent.ConcurrentHashMap;

/** The order in which a ConcurrentHashMap hands out its keys. */
public class ConcurrentMapOrder {
    public static void main(String[] args) {
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();
        for (String key : "pear fig apple plum cherry lime date".split(" ")) {
            map.put(key, key.length());
        }
        System.out.println(map);
    }
}
