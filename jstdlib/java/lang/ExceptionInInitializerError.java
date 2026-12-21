package java.lang;

/** Thrown when a class initializer throws an exception that is not an {@code Error}. */
public class ExceptionInInitializerError extends LinkageError {
    @SuppressWarnings("this-escape")
    public ExceptionInInitializerError() {
        initCause(null);
    }

    public ExceptionInInitializerError(Throwable thrown) {
        super(null, thrown);
    }

    public ExceptionInInitializerError(String message) {
        super(message, null);
    }

    public Throwable getException() {
        return getCause();
    }
}
