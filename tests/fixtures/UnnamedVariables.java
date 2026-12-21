import java.util.Map;
import java.util.TreeMap;

/** `_` for variables and patterns a program does not name (JEP 456). */
public class UnnamedVariables {
    record Pair(int a, int b) {}

    sealed interface Shape permits Square, Circle {}

    record Square(int side) implements Shape {}

    record Circle(int radius) implements Shape {}

    static int calls;

    static int next() {
        return ++calls;
    }

    static String kind(Shape shape) {
        return switch (shape) {
            case Square _ -> "square";
            case Circle _ -> "circle";
        };
    }

    public static void main(String[] args) {
        Object o = new Pair(1, 2);
        if (o instanceof Pair(var a, _)) {
            System.out.println(a);
        }
        switch (o) {
            case Pair(_, var b) when b > 1 -> System.out.println("second is " + b);
            default -> System.out.println("other");
        }
        System.out.println(kind(new Square(2)) + " " + kind(new Circle(4)));

        // The initializer runs though nothing can read the variable.
        var _ = next();
        int _ = next();
        System.out.println(calls);

        int n = 0;
        for (var _ : new int[] {1, 2, 3}) {
            n++;
        }
        try {
            Integer.parseInt("x");
        } catch (NumberFormatException _) {
            System.out.println(n);
        }
        new TreeMap<>(Map.of("a", 1, "b", 2)).forEach((_, value) -> System.out.println(value));
    }
}
