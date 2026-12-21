import java.util.*;
import java.util.function.Consumer;

/** Which LinkedHashMap calls in access order count as a modification to a running iteration or stream. */
public class LinkedHashMapAccessOrder {
    static void check(String name, Consumer<Map<Integer, Integer>> call) {
        Map<Integer, Integer> m = new LinkedHashMap<>(16, 0.75f, true);
        for (int i = 1; i <= 4; i++) m.put(i, i);
        Iterator<Integer> it = m.keySet().iterator();
        it.next();
        call.accept(m);
        String outcome;
        try {
            it.next();
            outcome = "no CME";
        } catch (ConcurrentModificationException e) {
            outcome = "CME";
        }
        System.out.println(name + ": " + outcome + " " + m);
    }

    /** Putting a key at the end where it already is moves nothing. */
    static void atEnd() {
        for (boolean access : new boolean[] {false, true}) {
            for (String key : new String[] {"a", "b", "c"}) {
                for (boolean first : new boolean[] {false, true}) {
                    LinkedHashMap<String, Integer> m = new LinkedHashMap<>(16, 0.75f, access);
                    m.put("a", 1);
                    m.put("b", 2);
                    m.put("c", 3);
                    Iterator<String> it = m.keySet().iterator();
                    it.next();
                    Integer old = first ? m.putFirst(key, 9) : m.putLast(key, 9);
                    String outcome;
                    try {
                        outcome = "next=" + it.next();
                    } catch (ConcurrentModificationException e) {
                        outcome = "CME";
                    }
                    System.out.println("access=" + access + " " + key + " first=" + first + ": " + old + " " + outcome + " " + m);
                }
            }
        }
    }

    public static void main(String[] args) {
        atEnd();
        check("get head", m -> m.get(1));
        check("get tail", m -> m.get(4));
        check("get absent", m -> m.get(9));
        check("getOrDefault head", m -> m.getOrDefault(1, 0));
        check("put existing head", m -> m.put(1, 10));
        check("put existing tail", m -> m.put(4, 40));
        check("putIfAbsent existing", m -> m.putIfAbsent(2, 0));
        check("replace", m -> m.replace(2, 20));
        check("computeIfPresent", m -> m.computeIfPresent(2, (k, v) -> v + 1));
        check("compute existing", m -> m.compute(2, (k, v) -> v + 1));
        check("merge existing", m -> m.merge(2, 1, Integer::sum));
        check("containsKey", m -> m.containsKey(2));
        Map<Integer, Integer> m = new LinkedHashMap<>(16, 0.75f, true);
        for (int i = 1; i <= 4; i++) m.put(i, i);
        try {
            for (Integer k : m.keySet()) {
                System.out.println("key " + k);
                m.get(1);
            }
        } catch (ConcurrentModificationException e) {
            System.out.println("threw CME");
        }
        try {
            m.keySet().stream().forEach(k -> { System.out.println("stream key " + k); m.get(2); });
        } catch (ConcurrentModificationException e) {
            System.out.println("stream threw CME");
        }
        System.out.println(m);
    }
}
