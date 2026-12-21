import java.util.*;

/**
 * A HashSet that grows while toList, toArray or sorted reads it. The JVM fills an array sized from
 * the set's size and overflows it; ours collects every element and throws ConcurrentModificationException.
 */
public class StreamSizedSinkOverflow {
    public static void main(String[] args) {
        Set<Integer> s = new HashSet<>(List.of(1, 2, 3, 4, 5, 6));
        try {
            s.stream().peek(x -> { if (x == 2) s.add(7); }).toList();
        } catch (RuntimeException e) {
            System.out.println(e);
        }
        Set<Integer> t = new HashSet<>(List.of(1, 2, 3, 4, 5, 6));
        try {
            t.stream().peek(x -> { if (x == 2) t.add(7); }).sorted().forEach(x -> { });
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}
