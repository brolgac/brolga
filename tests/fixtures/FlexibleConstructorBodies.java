/** Statements before `super(...)` and `this(...)` (JEP 513). */
public class FlexibleConstructorBodies {
    static class Base {
        Base(int n) {
            System.out.println("Base(" + n + ") sees " + describe());
        }

        String describe() {
            return "base";
        }
    }

    static class Sub extends Base {
        final String label;

        Sub(int n) {
            if (n < 0) {
                throw new IllegalArgumentException("negative: " + n);
            }
            int doubled = n * 2;
            label = "n=" + n;
            super(doubled);
        }

        // A field assigned before super() is set when the superclass constructor calls out.
        @Override
        String describe() {
            return label;
        }
    }

    static class Delegating {
        final int sum;

        Delegating(int a, int b) {
            sum = a + b;
        }

        Delegating(String text) {
            int n = Integer.parseInt(text);
            this(n, n + 1);
        }
    }

    class Inner extends Base {
        Inner() {
            int fromOuter = seed * 10;
            super(fromOuter);
        }
    }

    final int seed = 7;

    public static void main(String[] args) {
        System.out.println(new Sub(3).label);
        try {
            new Sub(-1);
        } catch (IllegalArgumentException e) {
            System.out.println(e.getMessage());
        }
        System.out.println(new Delegating("20").sum);
        try {
            new Delegating("twenty");
        } catch (NumberFormatException e) {
            System.out.println("not a number");
        }
        System.out.println(new FlexibleConstructorBodies().new Inner().describe());
    }
}
