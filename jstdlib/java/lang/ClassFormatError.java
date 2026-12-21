package java.lang;

/** Thrown when a class file is malformed or cannot be interpreted as a class file. */
public class ClassFormatError extends LinkageError {
    public ClassFormatError() {
        super();
    }

    public ClassFormatError(String s) {
        super(s);
    }
}
