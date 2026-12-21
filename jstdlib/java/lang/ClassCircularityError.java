package java.lang;

/** Thrown when a circularity is detected while initializing or linking a class. */
public class ClassCircularityError extends LinkageError {
    public ClassCircularityError() {
        super();
    }

    public ClassCircularityError(String s) {
        super(s);
    }
}
