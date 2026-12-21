import java.util.EnumSet;

// Each method here is called only by the runtime: `Point.toString` by `println(Object)` and
// `String.valueOf(Object)`, `Broken.toString` by the `Throwable(Throwable)` constructor, and
// `Color.values` by `Class.getEnumConstants`.

class Point {
    final int x;
    final int y;

    Point(int x, int y) {
        this.x = x;
        this.y = y;
    }

    @Override
    public String toString() {
        return "Point(" + x + ", " + y + ")";
    }
}

class Broken extends Exception {
    @Override
    public String toString() {
        return "Broken!";
    }
}

enum Color {
    RED,
    GREEN,
    BLUE
}

public class ReachCallbackOnly {
    public static void main(String[] args) {
        System.out.println(new Point(1, 2));
        Object o = new Point(3, 4);
        String s = String.valueOf(o);
        System.out.println(s.length());
        RuntimeException wrapped = new RuntimeException(new Broken());
        System.out.println(wrapped.getMessage());
        for (Color c : EnumSet.allOf(Color.class)) {
            System.out.println(c.ordinal());
        }
    }
}
