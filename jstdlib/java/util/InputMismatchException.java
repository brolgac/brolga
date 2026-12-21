package java.util;

/** Thrown by {@link Scanner} when the next token does not have the requested form. */
public class InputMismatchException extends NoSuchElementException {
    public InputMismatchException() {
    }

    public InputMismatchException(String s) {
        super(s);
    }
}
