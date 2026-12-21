// Covered ops inside `try` that the optimizer erases: class initialization guards, casts,
// `Object.<init>`, and the allocation and field accesses of a scalar-replaced object. Each erasure
// turns the op's exception check into a branch, and a handler left with no predecessor is removed.
public class CheckExceptionPlacement {
    static class C {
        static int s;
        static int t;

        static {
            System.out.println("C init");
        }
    }

    static class D {
        static int s;
        static int t;

        static {
            System.out.println("D init");
        }
    }

    static class F {
        static int s;
        static int t;

        static {
            System.out.println("F init");
        }
    }

    static class G {
        static int s;
        static int t;

        static {
            System.out.println("G init");
        }
    }

    static class H {
        static int s;
        static int t;

        static {
            System.out.println("H init");
        }
    }

    enum E { A, B }

    record R(String c) {}

    static class P {
        int x;
    }

    /** The second guard on `C` is erased, and the handler loses its only predecessor. */
    static void guardInTry() {
        C.s = 1;
        try {
            C.t = 2;
        } catch (RuntimeException e) {
        }
    }

    /** The guard inside `try` is erased; the handler stays and reads a static of `D`. */
    static int handlerReadsSameClass(int[] a) {
        D.s = 1;
        try {
            D.t = a[3];
        } catch (ArrayIndexOutOfBoundsException e) {
            return D.s + 10;
        }
        return D.t;
    }

    /** Guards erased in both copies of a `finally`. */
    static int guardInFinally(boolean fail) {
        F.s = 1;
        try {
            if (fail) {
                throw new IllegalStateException();
            }
            F.t = 1;
        } catch (IllegalStateException e) {
            F.t = 5;
        } finally {
            F.s += F.t;
        }
        return F.s;
    }

    /** The guard and its check are the whole block that starts the `try`. */
    static int guardAloneInBlock(boolean read) {
        G.s = 1;
        int v = 0;
        if (read) {
            try {
                v = G.t;
            } catch (RuntimeException e) {
                v = -1;
            }
        }
        return v + G.s;
    }

    static int nestedTry(int[] a) {
        H.s = 1;
        int r = 0;
        try {
            try {
                H.t = a[0];
                r = H.s;
            } catch (ArrayIndexOutOfBoundsException e) {
                r = H.s + 100;
            }
            H.t = 7;
            r += H.t;
        } catch (RuntimeException e) {
            r = -H.s;
        }
        return r;
    }

    /** The fuzzer's shape: a type switch with an enum label and a record pattern inside `try`. */
    static int patternSwitchEmpty(Object o) {
        try {
            switch (o) {
                case E.B -> { }
                case R(var q) -> { }
                default -> { }
            }
        } catch (Error e) {
        }
        return 0;
    }

    static int patternSwitch(Object o) {
        int r = 0;
        try {
            switch (o) {
                case E.B -> r = 1;
                case R(var q) -> r = q.length();
                default -> r = 3;
            }
        } catch (Error e) {
            r = -1;
        }
        return r;
    }

    /** A cast proven by its constant operand is erased inside `try`. */
    static int castInTry() {
        Object o = "abc";
        String s;
        try {
            s = (String) o;
        } catch (ClassCastException e) {
            return -1;
        }
        return s.length();
    }

    /** Field accesses inside `try` on an object that scalar replacement removes. */
    static int scalarInTry(int k) {
        P p = new P();
        int r;
        try {
            p.x = k;
            r = p.x * 2;
        } catch (RuntimeException e) {
            r = -1;
        }
        return r;
    }

    /**
     * `new Object()` inside `try`: devirtualization erases `Object.<init>`, and the allocation,
     * which may throw `OutOfMemoryError`, keeps its check.
     */
    static int newObjectInTry() {
        Object o;
        try {
            o = new Object();
        } catch (OutOfMemoryError e) {
            return -1;
        }
        return o != null ? 1 : 0;
    }

    /**
     * An allocation that opens the `try`, so its block holds only it and its check. Inside a
     * `try` the inliner keeps the constructor call, which the object escapes into, so scalar
     * replacement leaves it. Verification after each pass checks the shape if that changes.
     */
    static int newScalarInTry(int k) {
        int r;
        try {
            P p = new P();
            p.x = k;
            r = p.x + 1;
        } catch (OutOfMemoryError e) {
            r = -1;
        }
        return r;
    }

    /** A scalar-replaced allocation in a handler, whose check leaves the method. */
    static int newScalarInHandler(int[] a) {
        try {
            return a[5];
        } catch (ArrayIndexOutOfBoundsException e) {
            P p = new P();
            p.x = a.length;
            return p.x + 100;
        }
    }

    /**
     * The same in a handler that an outer `try` covers. There the constructor call is inside a
     * `try` too, so the allocation stays, as in `newScalarInTry`.
     */
    static int newScalarInNestedHandler(int[] a) {
        try {
            try {
                return a[5];
            } catch (ArrayIndexOutOfBoundsException e) {
                P p = new P();
                p.x = a.length;
                return p.x + 200;
            }
        } catch (OutOfMemoryError e) {
            return -1;
        }
    }

    interface Body {
        int run();
    }

    static String attempt(Body body) {
        try {
            return "value " + body.run();
        } catch (NullPointerException e) {
            return "NPE";
        }
    }

    public static void main(String[] args) {
        guardInTry();
        System.out.println("guard in try " + (C.s + C.t));
        System.out.println("handler reads same class " + handlerReadsSameClass(new int[1]));
        System.out.println("handler not taken " + handlerReadsSameClass(new int[] {0, 0, 0, 9}));
        System.out.println("guard in finally " + guardInFinally(false));
        System.out.println("guard in finally, thrown " + guardInFinally(true));
        System.out.println("guard alone in block " + guardAloneInBlock(true));
        System.out.println("guard alone, skipped " + guardAloneInBlock(false));
        System.out.println("nested try " + nestedTry(new int[] {4}));
        System.out.println("nested try, inner handler " + nestedTry(new int[0]));
        System.out.println("pattern switch null " + attempt(() -> patternSwitchEmpty(null)));
        System.out.println("pattern switch enum " + attempt(() -> patternSwitchEmpty(E.B)));
        System.out.println("pattern switch null " + attempt(() -> patternSwitch(null)));
        System.out.println("pattern switch enum " + attempt(() -> patternSwitch(E.B)));
        System.out.println("pattern switch other enum " + attempt(() -> patternSwitch(E.A)));
        System.out.println("pattern switch record " + attempt(() -> patternSwitch(new R("four"))));
        System.out.println("pattern switch null record field "
                + attempt(() -> patternSwitch(new R(null))));
        System.out.println("pattern switch string " + attempt(() -> patternSwitch("s")));
        System.out.println("cast in try " + castInTry());
        System.out.println("scalar in try " + scalarInTry(21));
        System.out.println("new Object in try " + newObjectInTry());
        System.out.println("new scalar in try " + newScalarInTry(41));
        System.out.println("new scalar in handler " + newScalarInHandler(new int[2]));
        System.out.println("handler not taken " + newScalarInHandler(new int[] {0, 0, 0, 0, 0, 6}));
        System.out.println("new scalar in nested handler " + newScalarInNestedHandler(new int[3]));
    }
}
