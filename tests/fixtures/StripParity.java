// Everything here names methods at run time: a stack overflow, a stack trace read as data, and an
// uncaught exception with a cause.
public class StripParity {
    static int depth(int n) {
        return depth(n + 1) + 1;
    }

    static void inner() {
        throw new IllegalStateException("inner");
    }

    static void outer() {
        try {
            inner();
        } catch (IllegalStateException e) {
            throw new RuntimeException("outer", e);
        }
    }

    public static void main(String[] args) {
        try {
            depth(0);
        } catch (StackOverflowError e) {
            System.out.println("overflow in " + e.getStackTrace()[0].getMethodName());
        }
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            System.out.println(frame);
        }
        outer();
    }
}
