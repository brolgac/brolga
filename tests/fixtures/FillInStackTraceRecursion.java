// A fillInStackTrace override that builds another exception of its own class makes the
// constructor call itself until the stack runs out. The error is catchable, and the program
// keeps running after it.
public class FillInStackTraceRecursion {
    static int depth;

    static class Again extends RuntimeException {
        Again() {
        }

        Again(String message) {
            super(message);
        }

        @Override
        public Throwable fillInStackTrace() {
            depth++;
            return new Again("again");
        }
    }

    static void attempt(String name, Runnable construct) {
        depth = 0;
        try {
            construct.run();
            System.out.println(name + ": no error");
        } catch (StackOverflowError e) {
            System.out.println(name + ": StackOverflowError " + (depth > 50));
        }
    }

    public static void main(String[] args) {
        for (int round = 0; round < 3; round++) {
            attempt("plain", () -> new Again());
            attempt("message", () -> new Again("first"));
        }
        System.out.println(new Again[2].length);
        System.out.println(new RuntimeException("after").getMessage());
    }
}
