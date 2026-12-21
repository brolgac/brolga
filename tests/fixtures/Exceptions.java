class AppException extends Exception {
    int code;

    AppException(String msg, int code) {
        super(msg);
        this.code = code;
    }
}

class SubAppException extends AppException {
    SubAppException(String msg, int code) {
        super(msg, code);
    }
}

class Holder {
    int x;
    Holder(int x) { this.x = x; }
    int getX() { return x; }
}

public class Exceptions {
    static int deepThrow(int depth, boolean sub) throws AppException {
        // Allocate live objects on each skipped stack frame to verify GC shadow-stack unwinding.
        Holder h = new Holder(depth);
        if (depth == 0) {
            if (sub) {
                throw new SubAppException("sub-boom", 42);
            }
            throw new AppException("app-boom", 7);
        }
        return h.getX() + deepThrow(depth - 1, sub);
    }

    static int testFinally(boolean shouldThrow) {
        int acc = 0;
        try {
            acc += 1;
            if (shouldThrow) {
                throw new IllegalArgumentException("bad-arg");
            }
            acc += 2;
        } catch (IllegalArgumentException e) {
            System.out.println(e.getMessage());
            acc += 10;
        } finally {
            acc += 100;
            System.out.println("finally-ran");
        }
        return acc;
    }

    static void rethrowThroughFinally() throws AppException {
        try {
            deepThrow(4, false);
        } finally {
            System.out.println("unwind-finally");
        }
    }

    public static void main(String[] args) {
        // 1. Subclass vs superclass catch order + cross-method unwinding
        try {
            deepThrow(5, true);
        } catch (SubAppException e) {
            System.out.println("caught-sub");
            System.out.println(e.getMessage());
            System.out.println(e.code);
        } catch (AppException e) {
            System.out.println("wrong-catch");
        }

        // 2. Rethrow through finally block
        try {
            rethrowThroughFinally();
        } catch (AppException e) {
            System.out.println("caught-app");
            System.out.println(e.getMessage());
            System.out.println(e.code);
        }

        // Trigger GC after unwinding multiple frames to verify shadow stack stayed balanced.
        System.gc();

        // 3. try / catch / finally normal and exceptional paths
        System.out.println(testFinally(false));
        System.out.println(testFinally(true));

        // 4. Runtime NullPointerException (field load & virtual call)
        try {
            Holder h = null;
            System.out.println(h.x);
        } catch (NullPointerException e) {
            System.out.println("caught-npe-field");
        }

        try {
            Holder h = null;
            System.out.println(h.getX());
        } catch (NullPointerException e) {
            System.out.println("caught-npe-call");
        }

        // 5. Runtime ArrayIndexOutOfBoundsException
        int[] xs = new int[3];
        try {
            System.out.println(xs[3]);
        } catch (ArrayIndexOutOfBoundsException e) {
            System.out.println("caught-aioobe-hi");
        }
        try {
            xs[-1] = 9;
        } catch (ArrayIndexOutOfBoundsException e) {
            System.out.println("caught-aioobe-lo");
        }

        // 6. Runtime ArithmeticException (/ by zero)
        try {
            int zero = xs.length - 3;
            System.out.println(10 / zero);
        } catch (ArithmeticException e) {
            System.out.println("caught-div-zero");
        }

        // 7. Runtime NegativeArraySizeException
        try {
            int neg = xs.length - 5;
            int[] bad = new int[neg];
            System.out.println(bad.length);
        } catch (NegativeArraySizeException e) {
            System.out.println("caught-neg-arr");
        }
    }
}
