// A class whose initializer throws becomes erroneous (JLS 12.4.2): the first use throws
// ExceptionInInitializerError, or the Error itself, and every later use NoClassDefFoundError.
public class ClassInitErrors {
    static class Boom {
        static int v = fail();

        static int fail() {
            throw new IllegalStateException("boom");
        }
    }

    static class BoomError {
        static int v = fail();

        static int fail() {
            throw new AssertionError("direct error");
        }
    }

    static class ReadsBoom {
        static int v = Boom.v;
    }

    static class BadSuper {
        static int v;

        static {
            if (v == 0) {
                throw new RuntimeException("bad super");
            }
        }
    }

    static class GoodSub extends BadSuper {
        static int w = 1;

        static {
            System.out.println("GoodSub initializer ran");
        }
    }

    interface BadInterface {
        int I = Integer.parseInt("nope");
    }

    static class Counted {
        static int attempts;

        static {
            attempts++;
            if (attempts < 5) {
                throw new RuntimeException("attempt " + attempts);
            }
        }
    }

    static class NoMessage {
        static int v;

        static {
            if (v == 0) {
                throw new RuntimeException();
            }
        }
    }

    /** A failure whose methods describe it differently from its message field. */
    static class Masked extends RuntimeException {
        Masked() {
            super("field");
        }

        @Override
        public String getMessage() {
            return "method";
        }

        @Override
        public String toString() {
            return "masked";
        }
    }

    /** The recorded cause of the second use names the class and the field, as the JVM's does. */
    static class MaskedFailure {
        static int v = fail();

        static int fail() {
            throw new Masked();
        }
    }

    static class Checked {
        static int v;

        static {
            try {
                v = Integer.parseInt("x");
            } catch (NumberFormatException e) {
                v = -1;
            }
        }
    }

    static void show(String label, Throwable t) {
        System.out.println(label + ": " + t);
        System.out.println("  message: " + t.getMessage());
        Throwable cause = t.getCause();
        while (cause != null) {
            System.out.println("  cause: " + cause + " | message: " + cause.getMessage());
            cause = cause.getCause();
        }
        if (t instanceof ExceptionInInitializerError e) {
            System.out.println("  getException: " + e.getException());
        }
    }

    public static void main(String[] args) {
        for (int i = 0; i < 2; i++) {
            try {
                System.out.println(Boom.v);
            } catch (Throwable t) {
                show("Boom " + i, t);
            }
        }
        for (int i = 0; i < 2; i++) {
            try {
                System.out.println(BoomError.v);
            } catch (Throwable t) {
                show("BoomError " + i, t);
            }
        }
        try {
            System.out.println(ReadsBoom.v);
        } catch (Throwable t) {
            show("ReadsBoom", t);
        }
        try {
            System.out.println(ReadsBoom.v);
        } catch (Throwable t) {
            show("ReadsBoom again", t);
        }
        for (int i = 0; i < 2; i++) {
            try {
                System.out.println(GoodSub.w);
            } catch (Throwable t) {
                show("GoodSub " + i, t);
            }
        }
        try {
            System.out.println(BadSuper.v);
        } catch (Throwable t) {
            show("BadSuper", t);
        }
        for (int i = 0; i < 2; i++) {
            try {
                System.out.println(BadInterface.I);
            } catch (Throwable t) {
                show("BadInterface " + i, t);
            }
        }
        for (int i = 0; i < 2; i++) {
            try {
                System.out.println(Counted.attempts);
            } catch (Throwable t) {
                show("Counted " + i, t);
            }
        }
        try {
            new NoMessage();
        } catch (Throwable t) {
            show("NoMessage", t);
        }
        Object array = new NoMessage[1];
        System.out.println("array of an erroneous class: " + (array != null));
        try {
            NoMessage.v = 1;
        } catch (Throwable t) {
            show("NoMessage write", t);
        }
        for (int i = 0; i < 2; i++) {
            try {
                System.out.println(MaskedFailure.v);
            } catch (Throwable t) {
                show("MaskedFailure " + i, t);
            }
        }
        System.out.println("Checked.v=" + Checked.v);
    }
}
