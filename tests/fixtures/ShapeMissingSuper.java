// Unused classes that name the classes this program's first lambda classes would be called: as
// superclass, as interface, and in casts, type tests, class literals, array types and catch
// types. The test deletes the class files that define those names.
import java.util.*;

class ShapeMissingSuper$$Lambda$0 {}

interface ShapeMissingSuper$$Lambda$1 {}

class ShapeMissingSuper$$Lambda$2 extends RuntimeException {}

class Dormant extends ShapeMissingSuper$$Lambda$0 {}

class Idle implements ShapeMissingSuper$$Lambda$1 {}

class Unused {
    static Object uses(Object o) {
        try {
            if (o instanceof ShapeMissingSuper$$Lambda$0) return (ShapeMissingSuper$$Lambda$0) o;
            if (o instanceof ShapeMissingSuper$$Lambda$0[][]) return ShapeMissingSuper$$Lambda$0.class;
            return new ShapeMissingSuper$$Lambda$0[1];
        } catch (ShapeMissingSuper$$Lambda$2 e) {
            return e;
        }
    }
}

public class ShapeMissingSuper {
    public static void main(String[] args) {
        Comparator<Integer> order =
                Comparator.<Integer>comparingInt(x -> x % 3).thenComparingInt(x -> -x);
        Integer[] a = {3, 1, 4, 1, 5, 9, 2, 6};
        Arrays.sort(a, order);
        System.out.println(Arrays.toString(a));
    }
}
