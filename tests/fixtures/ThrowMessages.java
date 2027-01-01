import java.util.Objects;

public class ThrowMessages {
    static String current = "before";

    static class Messages {
        static final String CONSTANT = "constant";
        static final String FIELD = initialize();

        static String initialize() {
            System.out.println("initialize");
            return "field";
        }
    }

    static void repeated(Object x, Object y) {
        Objects.requireNonNull(x, "first");
        Objects.requireNonNull(x, "second");
        Objects.requireNonNull(x, "third");
        Objects.requireNonNull(y, "other");
    }

    static void loop(Object[] values) {
        for (Object value : values) {
            Objects.requireNonNull(value, "element");
            System.out.println(value);
        }
    }

    static void check(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    static boolean change() {
        current = "after";
        return false;
    }

    static void shared(int n) {
        String message = "shared";
        try {
            if (n < 0) throw new IllegalArgumentException(message);
            System.out.println(message);
        } catch (IllegalArgumentException e) {
            System.gc();
            System.out.println(message == e.getMessage());
            throw e;
        }
    }

    static void run(int which, Object x) {
        int n = x == null ? -1 : 0;
        switch (which) {
            case 0 -> repeated(x, x);
            case 1 -> repeated("known", x);
            case 2 -> loop(new Object[] {"start", x});
            case 3 -> {
                if (n < 0) throw new IllegalArgumentException("n");
            }
            case 4 -> {
                if (n < 0) throw new IllegalArgumentException("n: " + n);
            }
            case 5 -> Objects.requireNonNull(x, () -> {
                System.out.println("supplier");
                return "supplied";
            });
            case 6 -> System.out.println(Objects.checkIndex(n, 1));
            case 7 -> check(n >= 0, "helper");
            case 8 -> Objects.requireNonNull(x, Messages.CONSTANT);
            case 9 -> Objects.requireNonNull(x, Messages.FIELD);
            case 10 -> shared(n);
            case 11 -> {
                String saved = current;
                check(change(), saved);
            }
            case 12 -> {
                String saved = "also used";
                check(n >= 0, saved);
                System.out.println(saved);
            }
        }
    }

    public static void main(String[] args) {
        for (int which = 0; which <= 12; which++) {
            for (Object x : new Object[] {"ok", null}) {
                System.out.println(which + " " + x);
                try {
                    run(which, x);
                } catch (RuntimeException e) {
                    System.out.println(e.getClass().getName() + " " + e.getMessage());
                    // Library frames and their source positions depend on the library build.
                    for (StackTraceElement frame : e.getStackTrace()) {
                        if (frame.getClassName().equals("ThrowMessages")) System.out.println(frame);
                    }
                }
            }
        }
    }
}
