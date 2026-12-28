// Uses, in code that runs, of a missing class that has the name this program's first lambda
// class would have. On a JVM each use ends in NoClassDefFoundError. The test deletes the two
// class files that define the names, and each use must then be a finding.
import java.util.*;

class ShapeMissingUses$$Lambda$0 {}

class ShapeMissingUses$$Lambda$1 extends RuntimeException {}

// A class of its own, because a JVM loads a catch type when it verifies the class.
class Catching {
    static void run() {
        try {
            throw new IllegalStateException();
        } catch (ShapeMissingUses$$Lambda$1 e) {
            System.out.println("caught");
        }
    }
}

public class ShapeMissingUses {
    static Object held;

    static void cast() {
        System.out.println((ShapeMissingUses$$Lambda$0) held);
    }

    static void typeTest() {
        System.out.println(held instanceof ShapeMissingUses$$Lambda$0);
    }

    static void literal() {
        System.out.println(ShapeMissingUses$$Lambda$0.class);
    }

    static void array() {
        System.out.println(new ShapeMissingUses$$Lambda$0[1].length);
    }

    static void arrayTest() {
        System.out.println(held instanceof ShapeMissingUses$$Lambda$0[][]);
    }

    static void catchType() {
        Catching.run();
    }

    static void use(String what, Runnable r) {
        try {
            r.run();
            System.out.println(what + " returned");
        } catch (Throwable e) {
            System.out.println(what + " " + e.getClass().getName());
        }
    }

    public static void main(String[] args) {
        Comparator<Integer> order =
                Comparator.<Integer>comparingInt(x -> x % 3).thenComparingInt(x -> -x);
        Integer[] a = {3, 1, 4, 1, 5};
        Arrays.sort(a, order);
        System.out.println(Arrays.toString(a));
        held = order;
        use("cast", ShapeMissingUses::cast);
        use("instanceof", ShapeMissingUses::typeTest);
        use("literal", ShapeMissingUses::literal);
        use("array", ShapeMissingUses::array);
        use("array instanceof", ShapeMissingUses::arrayTest);
        use("catch", ShapeMissingUses::catchType);
    }
}
