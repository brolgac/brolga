import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Static fields written after a constructor that can refuse its argument. Each scenario but the
 * first two holds a way for a refusal to reach code that reads a field still null.
 */
public class QuietRefusal {
    public static void main(String[] args) {
        String only = args.length > 0 ? args[0] : "";
        if (only.isEmpty() || only.equals("proven")) {
            proven();
        }
        if (only.isEmpty() || only.equals("leaked")) {
            leaked();
        }
        if (only.isEmpty() || only.equals("message")) {
            message();
        }
        if (only.isEmpty() || only.equals("cause")) {
            cause();
        }
        if (only.isEmpty() || only.equals("trace")) {
            trace();
        }
        if (only.isEmpty() || only.equals("initialized")) {
            initialized();
        }
        if (only.isEmpty() || only.equals("caught")) {
            caught();
        }
        if (only.isEmpty() || only.equals("handler")) {
            handler();
        }
    }

    static void proven() {
        for (int i = 0; i < 3; i++) {
            Proven.LIST.add("p" + i);
        }
        System.out.println(Proven.LIST + " " + Proven.SIZED.size() + " " + Proven.AFTER.length
                + " " + Proven.CHECKED.size() + " " + Proven.QUIET.size() + " " + Proven.OWN_REFUSAL.length);
    }

    static void leaked() {
        try {
            Leaked.touch();
        } catch (ExceptionInInitializerError e) {
            System.out.println("leaked: " + e.getCause().getMessage());
        }
        try {
            System.out.println("leaked read " + Holder.kept.size());
        } catch (NoClassDefFoundError e) {
            System.out.println("leaked read refused");
        }
    }

    static void message() {
        try {
            Told.touch();
        } catch (ExceptionInInitializerError e) {
            System.out.println("message: " + e.getCause().getMessage());
        }
    }

    static void cause() {
        try {
            Caused.touch();
        } catch (ExceptionInInitializerError e) {
            System.out.println("cause: " + e.getCause().getMessage());
        }
    }

    static void trace() {
        try {
            Heard.touch();
        } catch (ExceptionInInitializerError e) {
            System.out.println("trace: " + e.getCause().getMessage() + ", " + Log.seen);
        }
    }

    static void initialized() {
        try {
            Started.touch();
        } catch (ExceptionInInitializerError e) {
            System.out.println("initialized: " + e.getCause().getMessage() + ", " + Log.seen);
        }
    }

    static void caught() {
        System.out.println("caught: " + Caught.read());
    }

    static void handler() {
        System.out.println("handler: " + Handled.read() + ", " + Log.seen);
    }

    static class Refusing {
        final Object[] array;

        Refusing(int n) {
            if (n < 0) {
                throw new IllegalArgumentException("Illegal Capacity: " + n);
            }
            array = new Object[n];
        }

        Refusing(int n, Object who) {
            if (n < 0) {
                throw new IllegalArgumentException("refused " + who);
            }
            array = new Object[n];
        }

        Refusing(int n, Throwable cause) {
            if (n < 0) {
                throw new IllegalStateException(cause);
            }
            array = new Object[n];
        }

        int size() {
            return array.length;
        }
    }

    static class Constant {
        final Object[] array;

        Constant(int n) {
            if (n < 0) {
                throw new IllegalArgumentException("negative");
            }
            if (n == 0) {
                throw new UnsupportedOperationException();
            }
            array = new Object[n];
        }

        int size() {
            return array.length;
        }
    }

    static class Proven {
        static final Refusing CHECKED = new Refusing(2);
        static final Constant QUIET = new Constant(3);
        static final List<String> LIST = new ArrayList<>();
        static final List<String> SIZED = new ArrayList<>(5);
        static final Object[] AFTER = new Object[4];
        static final Object[] OWN_REFUSAL;

        static {
            if (AFTER.length < 0) {
                throw new IllegalStateException("never " + AFTER.length + " " + 1.5);
            }
            OWN_REFUSAL = new Object[6];
        }
    }

    static class Holder {
        static Leaked kept;
    }

    /** Publishes an instance, then fails before its field is written. */
    static class Leaked {
        static final Object[] ARRAY;

        static {
            Holder.kept = new Leaked();
            new Refusing(-1);
            ARRAY = new Object[1];
        }

        int size() {
            return ARRAY.length;
        }

        static void touch() {}
    }

    static class Reader {
        @Override
        public String toString() {
            try {
                return "holding " + Told.LIST.size();
            } catch (NullPointerException e) {
                return "no list yet";
            }
        }
    }

    static class Told {
        static final Refusing LIST = new Refusing(-1, new Reader());

        static void touch() {}
    }

    static class Cause extends RuntimeException {
        @Override
        public String toString() {
            try {
                return "cause of " + Caused.LIST.size();
            } catch (NullPointerException e) {
                return "no list for the cause";
            }
        }
    }

    static class Caused {
        static final Refusing LIST = new Refusing(-1, new Cause());

        static void touch() {}
    }

    static class Log {
        static String seen = "nothing";
    }

    static class Loud extends RuntimeException {
        Loud(String message) {
            super(message);
        }

        @Override
        public Throwable fillInStackTrace() {
            try {
                Log.seen = "filled with " + Heard.LIST.size();
            } catch (NullPointerException e) {
                Log.seen = "filled with no list";
            }
            return this;
        }
    }

    static class Shouting {
        Shouting(int n) {
            if (n < 0) {
                throw new Loud("loud");
            }
        }

        int size() {
            return 1;
        }
    }

    static class Heard {
        static final Shouting LIST = new Shouting(-1);

        static void touch() {}
    }

    static class Early extends RuntimeException {
        static {
            try {
                Log.seen = "early saw " + Started.LIST.size();
            } catch (NullPointerException e) {
                Log.seen = "early saw no list";
            }
        }

        Early() {}
    }

    static class Starting {
        Starting(int n) {
            if (n < 0) {
                throw new Early();
            }
        }

        int size() {
            return 2;
        }
    }

    static class Started {
        static final Starting LIST = new Starting(-1);

        static void touch() {}
    }

    /** Catches the refusal and leaves the field unwritten. */
    static class Caught {
        static Refusing LIST;

        static {
            try {
                LIST = new Refusing(-1);
            } catch (IllegalArgumentException e) {
                Log.seen = "caught";
            }
        }

        static String read() {
            try {
                return "holding " + LIST.size();
            } catch (NullPointerException e) {
                return "no list";
            }
        }
    }

    /** Reads the field in the handler, then writes it. */
    static class Handled {
        static ArrayDeque<String> LIST;

        static {
            try {
                new Refusing(-1);
            } catch (IllegalArgumentException e) {
                try {
                    Log.seen = "handler saw " + LIST.size();
                } catch (NullPointerException missing) {
                    Log.seen = "handler saw no list";
                }
            }
            LIST = new ArrayDeque<>(1);
        }

        static String read() {
            return "holding " + LIST.size();
        }
    }
}
