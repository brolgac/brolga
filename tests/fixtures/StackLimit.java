import java.util.function.IntUnaryOperator;

// Unbounded recursion of several shapes, each caught. Nothing printed depends on how deep the
// recursion got.
public class StackLimit {
    static int depth;

    static void recurse() {
        depth++;
        recurse();
    }

    static long sum(long n, Object keep) {
        return n + sum(n + 1, keep);
    }

    static boolean even(int n) {
        return n == 0 || odd(n - 1);
    }

    static boolean odd(int n) {
        return n != 0 && even(n - 1);
    }

    interface Shape {
        int sides();
    }

    // Recursion that allocates every 64 levels, so collections run near the limit. Every level
    // keeps an array alive, so a collection walks the whole stack.
    static int hoard(int n, Object keep) {
        return hoard(n + 1, n % 64 == 0 ? new int[] {n} : keep) + 1;
    }

    // Recursion through interface dispatch.
    static class Ring implements Shape {
        Shape next = this;

        public int sides() {
            return next.sides() + 1;
        }
    }

    // Recursion through the runtime: string concatenation calls toString.
    static class SelfDescribing {
        public String toString() {
            return "<" + this + ">";
        }
    }

    // Recursion through a lambda that calls itself.
    static IntUnaryOperator countdown;

    static class DeepInit {
        static int x = deep(0);

        static int deep(int n) {
            return deep(n + 1) + 1;
        }
    }

    // A handler that overflows again while handling the first overflow.
    static String nested() {
        try {
            recurse();
            return "no overflow";
        } catch (StackOverflowError first) {
            try {
                recurse();
                return "no second overflow";
            } catch (StackOverflowError second) {
                return "second overflow caught";
            }
        }
    }

    // Each level catches the overflow and recurses again, which overflows again at once.
    static int stubborn(int n) {
        try {
            return stubborn(n + 1) + 1;
        } catch (StackOverflowError e) {
            return 0;
        }
    }

    /** What {@code addSuppressed} and two calls of {@code initCause} do to {@code e}. */
    static void sealed(String what, Throwable e) {
        e.addSuppressed(new RuntimeException("s"));
        System.out.println(what + " suppressed " + e.getSuppressed().length);
        for (int i = 0; i < 2; i++) {
            try {
                e.initCause(new RuntimeException("c" + i));
                System.out.println(what + " initCause " + e.getCause());
            } catch (IllegalStateException x) {
                System.out.println(what + " " + x + " cause is e " + (x.getCause() == e));
            }
        }
    }

    public static void main(String[] args) {
        try {
            recurse();
        } catch (StackOverflowError e) {
            System.out.println("caught " + e + " message=" + e.getMessage() + " cause=" + e.getCause());
            sealed("StackOverflowError", e);
        }
        depth = 0;
        try {
            recurse();
        } catch (StackOverflowError e) {
            System.out.println("caught again " + e.getClass().getName() + " " + (depth > 1000));
        }
        try {
            System.out.println(sum(0, args));
        } catch (StackOverflowError e) {
            System.out.println("sum overflowed");
        }
        try {
            System.out.println(hoard(0, null));
        } catch (StackOverflowError e) {
            System.out.println("allocating recursion overflowed");
        }
        try {
            System.out.println(even(Integer.MAX_VALUE));
        } catch (StackOverflowError e) {
            System.out.println("mutual recursion overflowed");
        }
        try {
            System.out.println(new Ring().sides());
        } catch (StackOverflowError e) {
            System.out.println("interface dispatch overflowed");
        }
        try {
            System.out.println(new SelfDescribing());
        } catch (StackOverflowError e) {
            System.out.println("toString overflowed");
        }
        countdown = n -> n == Integer.MIN_VALUE ? 0 : countdown.applyAsInt(n - 1) + 1;
        try {
            System.out.println(countdown.applyAsInt(Integer.MAX_VALUE));
        } catch (StackOverflowError e) {
            System.out.println("lambda overflowed");
        }
        System.out.println(nested());
        System.out.println("stubborn " + (stubborn(0) > 0));
        for (int i = 0; i < 2; i++) {
            try {
                System.out.println(DeepInit.x);
            } catch (Throwable t) {
                System.out.println("DeepInit: " + t);
            }
        }
        System.out.println("the stack is usable: " + even(1000));
    }
}
