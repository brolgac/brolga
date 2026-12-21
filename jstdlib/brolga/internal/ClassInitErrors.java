package brolga.internal;

/**
 * The errors a failed class initialization throws (JLS 12.4.2). The runtime calls these when an
 * initializer throws, and when a later use finds the class erroneous. The messages are the JVM's.
 */
public final class ClassInitErrors {
    private ClassInitErrors() {}

    /** What the failed initialization throws: the failure itself when it is an {@code Error}. */
    public static Throwable thrown(Throwable failure) {
        return failure instanceof Error ? failure : new ExceptionInInitializerError(failure);
    }

    /**
     * The longest message the JVM records, in the bytes of modified UTF-8. It cuts the text there
     * and keeps no partial character.
     */
    private static final int MAX_RECORDED_BYTES = 2037;

    /**
     * The cause each later {@link NoClassDefFoundError} carries, with the failure's stack trace.
     * The message names the failure's class, its message field and the thread that is running,
     * as the JVM's does, and calls none of the failure's methods, so no code of the program runs
     * here.
     */
    public static ExceptionInInitializerError recorded(Throwable failure) {
        String message = Throwables.detailMessage(failure);
        String thread;
        if (Threads.cooperative()) {
            thread = Thread.currentThread().getName();
        } else {
            thread = RunningThread.name;
        }
        String text = "Exception " + failure.getClass().getName()
                + (message == null ? "" : ": " + message)
                + " [in thread \"" + thread + "\"]";
        ExceptionInInitializerError recorded = new ExceptionInInitializerError(cut(text));
        Throwables.shareTrace(failure, recorded);
        return recorded;
    }

    /** {@code text} up to the last whole character that ends within {@link #MAX_RECORDED_BYTES}. */
    private static String cut(String text) {
        int bytes = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            bytes += c == 0 ? 2 : c < 0x80 ? 1 : c < 0x800 ? 2 : 3;
            if (bytes > MAX_RECORDED_BYTES) {
                return text.substring(0, i);
            }
        }
        return text;
    }

    /** What a use of a class whose initialization failed throws. */
    public static NoClassDefFoundError noClassDef(String className, ExceptionInInitializerError recorded) {
        NoClassDefFoundError error = new NoClassDefFoundError("Could not initialize class " + className);
        error.initCause(recorded);
        return error;
    }
}
