/**
 * Small methods that lose every caller to inlining, beside one function for each way the
 * program can still name one. It ends with an uncaught exception, whose trace names methods
 * that have no function of their own.
 */
public class UncalledFunctions {
    interface Greeter {
        int greet();
    }

    static final class Hello implements Greeter {
        public int greet() {
            return 1;
        }
    }

    static final class Howdy implements Greeter {
        public int greet() {
            return 2;
        }
    }

    abstract static class Shape {
        abstract int area();
    }

    static final class Square extends Shape {
        int area() {
            return 4;
        }
    }

    static final class Circle extends Shape {
        int area() {
            return 3;
        }
    }

    static final class Only {
        int value() {
            return 7;
        }
    }

    static final class Named {
        @Override
        public String toString() {
            return "named";
        }
    }

    static final class Late {
        static int value;

        static {
            System.out.println("late initializer");
            value = 5;
        }
    }

    static final class Squares {
        static final int[] TABLE = {0, 1, 4, 9};
    }

    static final class Point {
        final int x;
        final int y;

        Point(int x, int y) {
            this.x = x;
            this.y = y;
        }
    }

    enum Color {
        RED,
        GREEN
    }

    static Object kept;
    static int runs;

    static int ask(Only only) {
        return only.value();
    }

    static void count() {
        runs++;
    }

    static int sum(Point p) {
        return p.x + p.y;
    }

    static int outer(int v) {
        return middle(v);
    }

    static int middle(int v) {
        return inner(v);
    }

    static int inner(int v) {
        if (v == 0) {
            throw new IllegalStateException("zero");
        }
        return v;
    }

    static int large(int n) {
        int total = 0;
        for (int i = 0; i < n; i++) {
            if (i % 3 == 0) {
                total += i * 7;
            } else if (i % 5 == 0) {
                total -= i;
            } else if (i % 7 == 0) {
                total ^= i << 2;
            } else {
                total += Integer.bitCount(i) * 31 + Integer.numberOfTrailingZeros(i + 1);
            }
        }
        return total;
    }

    static int deep(int n) {
        int total = 0;
        for (int i = 0; i < n; i++) {
            if (i % 2 == 0) {
                total += large(i) * 3;
            } else if (i % 5 == 0) {
                total -= large(i + 1);
            } else {
                total ^= large(i + 2) << 1;
            }
        }
        return total + large(n) + large(n * 2) + large(n * 3);
    }

    static void recover() {
        System.out.println(deep(3));
    }

    // The cast is proven, so its handler is removed, and with it the only call of `recover`.
    static int guarded() {
        Object point = new Point(3, 4);
        try {
            return ((Point) point).y;
        } catch (ClassCastException e) {
            recover();
            return 0;
        }
    }

    static String describe(Color color) {
        switch (color) {
            case RED:
                return "warm";
            default:
                return "cool";
        }
    }

    public static void main(String[] args) throws InterruptedException {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook")));

        Point point = new Point(args.length + 1, 2);
        kept = point;
        System.out.println(sum(point));
        System.out.println(large(args.length + 50));
        System.out.println(guarded());

        Greeter[] greeters = {new Hello(), new Howdy()};
        Shape[] shapes = {new Square(), new Circle()};
        for (int i = 0; i < 2; i++) {
            System.out.println(greeters[i].greet() + shapes[i].area());
        }
        System.out.println(ask(new Only()));

        Object named = new Named();
        System.out.println("it is " + named);
        System.out.println(point.getClass().getSimpleName());

        System.out.println(Late.value);
        System.out.println(Squares.TABLE[args.length + 2]);

        for (Color color : Color.values()) {
            System.out.println(describe(color));
        }

        Runnable task = UncalledFunctions::count;
        Thread thread = new Thread(task);
        thread.start();
        thread.join();
        System.out.println(runs);

        System.out.println(outer(args.length));
    }
}
