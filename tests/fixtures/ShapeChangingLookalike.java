// A class of the program's own with the name of a lambda class, whose comparator changes the
// comparator it holds while it sorts.
import java.util.*;

final class ShapeChangingLookalike$$Lambda$0 implements Comparator<Integer> {
    Comparator<Integer> inner;
    private final Comparator<Integer> after;
    private int calls;

    ShapeChangingLookalike$$Lambda$0(Comparator<Integer> inner, Comparator<Integer> after) {
        this.inner = inner;
        this.after = after;
    }

    public int compare(Integer a, Integer b) {
        int order = inner.compare(a, b);
        if (++calls == 3) inner = after;
        return order;
    }
}

public class ShapeChangingLookalike {
    static boolean later;

    public static void main(String[] args) {
        // The two order alike, so the result does not depend on how the sort goes about it.
        Comparator<Integer> first = (a, b) -> Integer.compare(a, b);
        Comparator<Integer> second = (a, b) -> {
            later = true;
            return Integer.compare(a, b);
        };
        Integer[] items = {3, 1, 4, 15, 9, 2, 6, 5};
        Arrays.sort(items, new ShapeChangingLookalike$$Lambda$0(first, second));
        System.out.println(Arrays.toString(items) + " " + later);
    }
}
